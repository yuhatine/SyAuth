package com.swiftlogin.core.antibot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Tracks failed challenge timestamps per IP key within a sliding retention window.
 *
 * <p>Bounded at a maximum capacity (default 100,000 IP keys).
 */
public final class ChallengeHistory {

  public static final int DEFAULT_MAX_IP_KEYS = 100_000;
  public static final Duration DEFAULT_RETENTION = Duration.ofMinutes(30);

  private final Clock clock;
  private final int maxIpKeys;
  private final Duration retention;

  private final ConcurrentMap<String, Deque<Instant>> failuresByIp = new ConcurrentHashMap<>();

  public ChallengeHistory(Clock clock) {
    this(clock, DEFAULT_RETENTION, DEFAULT_MAX_IP_KEYS);
  }

  public ChallengeHistory(Clock clock, int maxIpKeys) {
    this(clock, DEFAULT_RETENTION, maxIpKeys);
  }

  public ChallengeHistory(Clock clock, Duration retention, int maxIpKeys) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.retention = retention != null && !retention.isNegative() ? retention : DEFAULT_RETENTION;
    this.maxIpKeys = maxIpKeys > 0 ? maxIpKeys : DEFAULT_MAX_IP_KEYS;
  }

  /**
   * Records a failed challenge attempt from the given IP key.
   *
   * @param ipKey IP key
   */
  public void recordFailure(String ipKey) {
    if (ipKey == null || ipKey.isBlank()) {
      return;
    }
    Instant now = clock.instant();
    Deque<Instant> queue = failuresByIp.get(ipKey);
    if (queue == null) {
      if (failuresByIp.size() >= maxIpKeys) {
        purgeExpired();
      }
      if (failuresByIp.size() >= maxIpKeys) {
        return;
      }
      queue = failuresByIp.computeIfAbsent(ipKey, k -> new ArrayDeque<>());
    }

    synchronized (queue) {
      queue.addLast(now);
      Instant cutoff = now.minus(retention);
      while (!queue.isEmpty() && queue.peekFirst().isBefore(cutoff)) {
        queue.removeFirst();
      }
    }
  }

  /**
   * Returns the number of failed challenges recorded from this IP key within the sliding window.
   *
   * @param ipKey IP key
   * @param window duration window
   * @return failure count
   */
  public int recentFailures(String ipKey, Duration window) {
    if (ipKey == null
        || ipKey.isBlank()
        || window == null
        || window.isZero()
        || window.isNegative()) {
      return 0;
    }
    Deque<Instant> queue = failuresByIp.get(ipKey);
    if (queue == null) {
      return 0;
    }
    Instant now = clock.instant();
    Instant cutoff = now.minus(window);
    synchronized (queue) {
      int count = 0;
      for (Instant t : queue) {
        if (!t.isBefore(cutoff) && !t.isAfter(now)) {
          count++;
        }
      }
      return count;
    }
  }

  /** Purges expired entries older than the retention duration. */
  public void purgeExpired() {
    Instant now = clock.instant();
    Instant cutoff = now.minus(retention);
    failuresByIp
        .entrySet()
        .removeIf(
            entry -> {
              synchronized (entry.getValue()) {
                while (!entry.getValue().isEmpty()
                    && entry.getValue().peekFirst().isBefore(cutoff)) {
                  entry.getValue().removeFirst();
                }
                return entry.getValue().isEmpty();
              }
            });
  }

  public int trackedIpCount() {
    return failuresByIp.size();
  }
}
