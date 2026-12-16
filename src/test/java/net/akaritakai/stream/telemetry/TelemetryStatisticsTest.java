package net.akaritakai.stream.telemetry;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.telemetry.TelemetryEvent;
import net.akaritakai.stream.models.telemetry.TelemetryEventRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@Category(UnitTests.class)
public class TelemetryStatisticsTest {
  static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

  private final UUID _id = UUID.randomUUID();
  private final TelemetryStatistics _statistics = new TelemetryStatistics(_id);

  static TelemetryEvent event(UUID id, Instant timestamp, Double position) {
    return TelemetryEvent.builder()
        .request(TelemetryEventRequest.builder()
            .id(id)
            .timestamp(timestamp)
            .videoPosition(position)
            .muted(position == null)
            .build())
        .build();
  }

  private TelemetryEventRequest at(Instant now) {
    return _statistics.compute(now).orElseThrow().getRequest();
  }

  @Test
  public void nothingStoredGivesNothing() {
    assertTrue(_statistics.compute(START).isEmpty());
  }

  @Test
  public void aWrongClockAndUnevenDelaysCancelOut() {
    // The viewer's clock is an hour slow. Packets take 50 ms, except some that take longer.
    long[] delays = {300, 50, 800, 120, 400};
    for (int i = 0; i < delays.length; i++) {
      Instant sent = START.plusSeconds(i);
      _statistics.storeEvent(event(_id, sent.minusSeconds(3600), 100.0 + i), sent.plusMillis(delays[i]));
    }
    Instant now = START.plusMillis(4900);
    assertEquals(104.9, at(now).getVideoPosition(), 0.051); // only the 50 ms delay is left
    assertEquals("the time that the position is for", now, at(now).getTimestamp());
  }

  @Test
  public void jitterIsTheDelayBeyondTheFastestPacket() throws Exception {
    long[] delays = {300, 50, 800, 120, 400}; // 250, 0, 750, 70 and 350 ms more than the fastest
    for (int i = 0; i < delays.length; i++) {
      Instant sent = START.plusSeconds(i);
      _statistics.storeEvent(event(_id, sent, 100.0 + i), sent.plusMillis(delays[i]));
    }
    TelemetryEvent event = _statistics.compute(START.plusSeconds(5)).orElseThrow();
    assertEquals(0.284, event.getAvgJitter(), 0.001);
    assertEquals(0.750, event.getMaxJitter(), 0.001);

    JsonNode json = new ObjectMapper().valueToTree(event);
    assertEquals(0.284, json.get("avgJitter").asDouble(), 0.001);
    assertEquals(0.750, json.get("maxJitter").asDouble(), 0.001);
  }

  @Test
  public void jitterIsUnknownFromOnePacketOrWithoutAPosition() {
    _statistics.storeEvent(event(_id, START, 100.0), START);
    TelemetryEvent one = _statistics.compute(START).orElseThrow();
    assertNull(one.getAvgJitter());
    assertNull(one.getMaxJitter());
    assertFalse(new ObjectMapper().valueToTree(one).has("avgJitter"));

    _statistics.storeEvent(event(_id, START.plusSeconds(1), null), START.plusSeconds(1));
    assertNull(_statistics.compute(START.plusSeconds(1)).orElseThrow().getMaxJitter());
  }

  @Test
  public void aSeekStartsAfresh() {
    _statistics.storeEvent(event(_id, START, 100.0), START);
    _statistics.storeEvent(event(_id, START.plusSeconds(1), 101.0), START.plusSeconds(1));
    _statistics.storeEvent(event(_id, START.plusSeconds(2), 500.0), START.plusSeconds(2));
    assertEquals(500.5, at(START.plusMillis(2500)).getVideoPosition(), 0.001);
  }

  @Test
  public void aSilentViewerIsNotAssumedToPlayOn() {
    _statistics.storeEvent(event(_id, START, 100.0), START);
    assertEquals(102.0, at(START.plusSeconds(2)).getVideoPosition(), 0.001);
    assertEquals(103.0, at(START.plusSeconds(30)).getVideoPosition(), 0.001);
    assertEquals(START.plusSeconds(3), at(START.plusSeconds(30)).getTimestamp());
  }

  @Test
  public void aViewerWhoStopsHasNoPosition() {
    _statistics.storeEvent(event(_id, START, 100.0), START);
    _statistics.storeEvent(event(_id, START.plusSeconds(1), null), START.plusSeconds(1));
    TelemetryEventRequest row = at(START.plusSeconds(1));
    assertNull(row.getVideoPosition());
    assertTrue("the rest comes from the newest packet", row.isMuted());
    assertEquals(START.plusSeconds(1), row.getTimestamp());
  }

  @Test
  public void aPositionWithoutATimestampIsPassedOn() {
    _statistics.storeEvent(event(_id, null, 100.0), START);
    assertEquals(100.0, at(START.plusSeconds(1)).getVideoPosition(), 0.0);
    assertNull(at(START.plusSeconds(1)).getTimestamp());
  }
}
