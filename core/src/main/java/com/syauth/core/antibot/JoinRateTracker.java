package com.swiftlogin.core.antibot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Tracks join attempt rates globally and per IP key using 1-second buckets.
 *
 * <p>Memory usage does not scale with the total volume of attempts. The per-IP tracking map is
 * bounded at a configurable maximum capacity (default 100,000 keys).
 */
public final class JoinRateTracker {

  public static final int DEFAULT_MAX_IP_KEYS = 100_000;
  public static final long DEFAULT_RETENTION_SECONDS = 3600;

  private final Clock clock;
  private final int maxIpKeys;
  private final long retentionSeconds;
  private final Consumer<String> warningLogger;

  private final ConcurrentNavigableMap<Long, LongAdder> globalBuckets =
      new ConcurrentSkipListMap<>();
  private final ConcurrentMap<String, IpRateEntry> ipEntries = new ConcurrentHashMap<>();
  private final AtomicReference<Instant> lastCapWarning = new AtomicReference<>(Instant.EPOCH);

  public JoinRateTracker(Clock clock) {
    this(clock, DEFAULT_RETENTION_SECONDS, DEFAULT_MAX_IP_KEYS, null);
  }

  public JoinRateTracker(Clock clock, Consumer<String> warningLogger) {
    this(clock, DEFAULT_RETENTION_SECONDS, DEFAULT_MAX_IP_KEYS, warningLogger);
  }

  public JoinRateTracker(
      Clock clock, long retentionSeconds, int maxIpKeys, Consumer<String> warningLogger) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.retentionSeconds = retentionSeconds > 0 ? retentionSeconds : DEFAULT_RETENTION_SECONDS;
    this.maxIpKeys = maxIpKeys > 0 ? maxIpKeys : DEFAULT_MAX_IP_KEYS;
    this.warningLogger = warningLogger;
  }

  /**
   * Records a join attempt.
   *
   * @param ipKey optional usable IP key
   */
  public void recordAttempt(Optional<String> ipKey) {
    Instant now = clock.instant();
    long nowSec = now.getEpochSecond();

    // Always increment global 1-second bucket
    globalBuckets.computeIfAbsent(nowSec, s -> new LongAdder()).increment();

    if (ipKey == null || ipKey.isEmpty()) {
      return;
    }

    String key = ipKey.get();
    IpRateEntry existing = ipEntries.get(key);
    if (existing != null) {
      existing.record(nowSec, retentionSeconds);
      return;
    }

    if (ipEntries.size() >= maxIpKeys) {
      purgeExpired();
    }

    if (ipEntries.size() >= maxIpKeys) {
      logCapWarning(now);
      return;
    }

    ipEntries.computeIfAbsent(key, k -> new IpRateEntry()).record(nowSec, retentionSeconds);
  }

  /**
   * Returns the number of attempts recorded from the specified IP key within the sliding window.
   *
   * @param ipKey IP key
   * @param window duration window
   * @return attempt count
   */
  public int attemptsFrom(String ipKey, Duration window) {
    if (ipKey == null
        || ipKey.isBlank()
        || window == null
        || window.isNegative()
        || window.isZero()) {
      return 0;
    }
    IpRateEntry entry = ipEntries.get(ipKey);
    if (entry == null) {
      return 0;
    }
    long nowSec = clock.instant().getEpochSecond();
    return entry.countInWindow(nowSec, window.toSeconds());
  }

  /**
   * Returns the total global attempt count within the sliding window.
   *
   * @param window duration window
   * @return total attempts
   */
  public int globalAttempts(Duration window) {
    if (window == null || window.isNegative() || window.isZero()) {
      return 0;
    }
    long nowSec = clock.instant().getEpochSecond();
    long minSec = nowSec - window.toSeconds() + 1;
    long sum = 0;
    for (Map.Entry<Long, LongAdder> entry :
        globalBuckets.subMap(minSec, true, nowSec, true).entrySet()) {
      sum += entry.getValue().sum();
    }
    return (int) Math.min(sum, Integer.MAX_VALUE);
  }

  /** Purges expired 1-second buckets and idle IP entries older than the retention window. */
  public void purgeExpired() {
    long nowSec = clock.instant().getEpochSecond();
    long cutoff = nowSec - retentionSeconds;

    // Prune global buckets older than cutoff
    globalBuckets.headMap(cutoff, false).clear();

    // Prune expired IP entries
    ipEntries.entrySet().removeIf(e -> e.getValue().isExpired(nowSec, retentionSeconds));
  }

  private void logCapWarning(Instant now) {
    Instant last = lastCapWarning.get();
    if (now.isAfter(last.plusSeconds(60))) {
      if (lastCapWarning.compareAndSet(last, now) && warningLogger != null) {
        warningLogger.accept(
            "Anti-bot join rate tracker capacity limit reached ("
                + maxIpKeys
                + " keys). Not tracking new IP keys until capacity frees.");
      }
    }
  }

  public int trackedIpCount() {
    return ipEntries.size();
  }

  private static final class IpRateEntry {
    private final Deque<Bucket> buckets = new ArrayDeque<>();

    synchronized void record(long nowSec, long maxRetention) {
      Bucket last = buckets.peekLast();

      if (last != null && last.second == nowSec) {
        last.count++;
      } else {
        buckets.addLast(new Bucket(nowSec, 1));
        long cutoff = nowSec - maxRetention;
        while (!buckets.isEmpty() && buckets.peekFirst().second < cutoff) {
          buckets.removeFirst();
        }
      }
    }

    synchronized int countInWindow(long nowSec, long windowSec) {
      long minSec = nowSec - windowSec + 1;
      int sum = 0;
      for (Bucket b : buckets) {
        if (b.second >= minSec && b.second <= nowSec) {
          sum += b.count;
        }
      }
      return sum;
    }

    synchronized boolean isExpired(long nowSec, long maxRetention) {
      return buckets.isEmpty() || buckets.peekLast().second < (nowSec - maxRetention);
    }
  }

  private static final class Bucket {
    final long second;
    int count;

    Bucket(long second, int count) {
      this.second = second;
      this.count = count;
    }
  }
}
