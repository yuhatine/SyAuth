package com.swiftlogin.core.antibot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Tracks distinct player names sharing a common series key observed from each IP key within a
 * sliding window.
 *
 * <p>Bounded at a configurable maximum capacity (default 100,000 IP keys).
 */
public final class NameSeriesTracker {

  public static final int DEFAULT_MAX_IP_KEYS = 100_000;
  public static final Duration DEFAULT_RETENTION = Duration.ofMinutes(30);

  private final Clock clock;
  private final int maxIpKeys;
  private final Duration retention;
  private final Consumer<String> warningLogger;

  private final ConcurrentMap<String, IpSeriesEntry> ipEntries = new ConcurrentHashMap<>();
  private final AtomicReference<Instant> lastCapWarning = new AtomicReference<>(Instant.EPOCH);

  public NameSeriesTracker(Clock clock) {
    this(clock, DEFAULT_RETENTION, DEFAULT_MAX_IP_KEYS, null);
  }

  public NameSeriesTracker(Clock clock, Consumer<String> warningLogger) {
    this(clock, DEFAULT_RETENTION, DEFAULT_MAX_IP_KEYS, warningLogger);
  }

  public NameSeriesTracker(
      Clock clock, Duration retention, int maxIpKeys, Consumer<String> warningLogger) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.retention = retention != null && !retention.isNegative() ? retention : DEFAULT_RETENTION;
    this.maxIpKeys = maxIpKeys > 0 ? maxIpKeys : DEFAULT_MAX_IP_KEYS;
    this.warningLogger = warningLogger;
  }

  /**
   * Records a player name under the given series key for an IP key, and returns the number of
   * distinct names sharing that series key seen from that IP in the specified window.
   *
   * @param ipKey IP key
   * @param nameKey normalized name key
   * @param seriesKey extracted series key
   * @param window duration window
   * @return count of distinct names seen in the window
   */
  public int recordAndCount(String ipKey, String nameKey, String seriesKey, Duration window) {
    if (ipKey == null
        || ipKey.isBlank()
        || nameKey == null
        || nameKey.isBlank()
        || seriesKey == null
        || seriesKey.isBlank()
        || window == null
        || window.isZero()
        || window.isNegative()) {
      return 0;
    }

    Instant now = clock.instant();
    IpSeriesEntry entry = ipEntries.get(ipKey);
    if (entry != null) {
      return entry.recordAndCount(nameKey, seriesKey, now, window);
    }

    if (ipEntries.size() >= maxIpKeys) {
      purgeExpired();
    }

    if (ipEntries.size() >= maxIpKeys) {
      logCapWarning(now);
      return 0;
    }

    return ipEntries
        .computeIfAbsent(ipKey, k -> new IpSeriesEntry())
        .recordAndCount(nameKey, seriesKey, now, window);
  }

  /** Purges entries whose activity is older than the retention duration. */
  public void purgeExpired() {
    Instant now = clock.instant();
    ipEntries.entrySet().removeIf(e -> e.getValue().isExpired(now, retention));
  }

  private void logCapWarning(Instant now) {
    Instant last = lastCapWarning.get();
    if (now.isAfter(last.plusSeconds(60))) {
      if (lastCapWarning.compareAndSet(last, now) && warningLogger != null) {
        warningLogger.accept(
            "Anti-bot name series tracker capacity limit reached ("
                + maxIpKeys
                + " keys). Not tracking new IP keys until capacity frees.");
      }
    }
  }

  public int trackedIpCount() {
    return ipEntries.size();
  }

  private static final class IpSeriesEntry {
    private final ConcurrentMap<String, ConcurrentMap<String, Instant>> series =
        new ConcurrentHashMap<>();
    private volatile Instant lastActivity = Instant.EPOCH;

    synchronized int recordAndCount(
        String nameKey, String seriesKey, Instant now, Duration window) {
      lastActivity = now;
      ConcurrentMap<String, Instant> names =
          series.computeIfAbsent(seriesKey, k -> new ConcurrentHashMap<>());
      names.put(nameKey, now);

      Instant cutoff = now.minus(window);
      names.entrySet().removeIf(e -> e.getValue().isBefore(cutoff));
      return names.size();
    }

    synchronized boolean isExpired(Instant now, Duration maxRetention) {
      return lastActivity.isBefore(now.minus(maxRetention));
    }
  }
}
