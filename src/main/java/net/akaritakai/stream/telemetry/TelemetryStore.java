package net.akaritakai.stream.telemetry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.akaritakai.stream.models.telemetry.TelemetryEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class TelemetryStore implements TelemetryStoreMBean {
  private static final Logger LOG = LoggerFactory.getLogger(TelemetryStore.class);

  private static final int MAX_NUMBER_OF_USERS = 1000;
  private static final Duration MAX_USER_TTL = Duration.ofMinutes(1);

  private final Cache<UUID, TelemetryStatistics> _cache;

  public TelemetryStore() {
    this(Ticker.systemTicker());
  }

  TelemetryStore(Ticker ticker) {
    _cache = CacheBuilder.newBuilder()
        .ticker(ticker)
        // Each report looks its viewer up, which counts as access. Listing the viewers doesn't.
        .expireAfterAccess(MAX_USER_TTL)
        .maximumSize(MAX_NUMBER_OF_USERS)
        .build();
  }

  @Override
  public Collection<TelemetryEvent> getTelemetry() {
    // Copied first, because the cache's size counts expired viewers, and toList() fails if the size is wrong
    return new ArrayList<>(_cache.asMap().values())
            .stream()
            .map(TelemetryStatistics::compute)
            .flatMap(Optional::stream)
            .toList();
  }

  @Override
  public long size() {
    return _cache.size();
  }

  public void storeEvent(TelemetryEvent event) {
    try {
      _cache.get(event.getRequest().getId(), () -> new TelemetryStatistics(event.getRequest().getId()))
          .storeEvent(event);
    } catch (ExecutionException e) {
      LOG.warn("Unexpected exception", e.getCause());
    }
  }
}
