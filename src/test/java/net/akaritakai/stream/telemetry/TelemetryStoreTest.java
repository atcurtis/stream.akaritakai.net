package net.akaritakai.stream.telemetry;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import com.google.common.base.Ticker;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.telemetry.TelemetryEvent;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static net.akaritakai.stream.telemetry.TelemetryStatisticsTest.START;
import static net.akaritakai.stream.telemetry.TelemetryStatisticsTest.event;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@Category(UnitTests.class)
public class TelemetryStoreTest {
  private final AtomicLong _nanos = new AtomicLong();
  private final TelemetryStore _store = new TelemetryStore(new Ticker() {
    @Override
    public long read() {
      return _nanos.get();
    }
  });

  private void pass(int seconds) {
    _nanos.addAndGet(Duration.ofSeconds(seconds).toNanos());
  }

  @Test
  public void aViewerWithNoPositionDoesNotHideTheOthers() {
    UUID waiting = UUID.randomUUID();
    _store.storeEvent(event(waiting, START, null));
    _store.storeEvent(event(UUID.randomUUID(), START, 100.0));

    assertEquals(2, _store.getTelemetry().size());
    TelemetryEvent row = _store.getTelemetry().stream()
        .filter(e -> e.getRequest().getId().equals(waiting)).findFirst().orElseThrow();
    assertNull(row.getRequest().getVideoPosition());
  }

  @Test
  public void aViewerWhoKeepsReportingStaysListed() {
    UUID id = UUID.randomUUID();
    for (int i = 0; i < 10; i++) {
      _store.storeEvent(event(id, START.plusSeconds(20L * i), 20.0 * i));
      pass(20);
      assertEquals("after " + 20 * (i + 1) + " s", 1, _store.getTelemetry().size());
    }
  }

  @Test
  public void aViewerWhoLeavesIsNoLongerListed() {
    _store.storeEvent(event(UUID.randomUUID(), START, 100.0));
    for (int i = 0; i < 3; i++) {
      pass(19);
      assertEquals("listing the viewers must not keep them", 1, _store.getTelemetry().size());
    }
    pass(4);
    assertEquals(0, _store.getTelemetry().size());
  }
}
