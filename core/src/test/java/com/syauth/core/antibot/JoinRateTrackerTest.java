package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JoinRateTrackerTest {

  private MutableClock clock;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-10-21T12:00:00Z"));
  }

  @Test
  void slidingWindowAndBucketAggregation() {
    JoinRateTracker tracker = new JoinRateTracker(clock);

    // Record 3 attempts for same IP at t=0
    tracker.recordAttempt(Optional.of("1.2.3.4"));
    tracker.recordAttempt(Optional.of("1.2.3.4"));
    tracker.recordAttempt(Optional.of("1.2.3.4"));

    assertEquals(3, tracker.attemptsFrom("1.2.3.4", Duration.ofSeconds(10)));
    assertEquals(3, tracker.globalAttempts(Duration.ofSeconds(10)));

    // Advance 5 seconds, record 2 more attempts
    clock.advance(Duration.ofSeconds(5));
    tracker.recordAttempt(Optional.of("1.2.3.4"));
    tracker.recordAttempt(Optional.of("1.2.3.4"));

    assertEquals(5, tracker.attemptsFrom("1.2.3.4", Duration.ofSeconds(10)));
    assertEquals(5, tracker.globalAttempts(Duration.ofSeconds(10)));

    // A smaller window of 3 seconds only sees the last 2 attempts
    assertEquals(2, tracker.attemptsFrom("1.2.3.4", Duration.ofSeconds(3)));
    assertEquals(2, tracker.globalAttempts(Duration.ofSeconds(3)));
  }

  @Test
  void bucketExpiry() {
    JoinRateTracker tracker = new JoinRateTracker(clock);

    tracker.recordAttempt(Optional.of("1.2.3.4"));

    // Advance 15 seconds; a 10s window expires
    clock.advance(Duration.ofSeconds(15));
    assertEquals(0, tracker.attemptsFrom("1.2.3.4", Duration.ofSeconds(10)));
    assertEquals(0, tracker.globalAttempts(Duration.ofSeconds(10)));

    // But a 20s window still sees it
    assertEquals(1, tracker.attemptsFrom("1.2.3.4", Duration.ofSeconds(20)));
    assertEquals(1, tracker.globalAttempts(Duration.ofSeconds(20)));
  }

  @Test
  void globalCountWhenIpKeyIsEmpty() {
    JoinRateTracker tracker = new JoinRateTracker(clock);

    tracker.recordAttempt(Optional.empty());
    tracker.recordAttempt(Optional.empty());

    assertEquals(2, tracker.globalAttempts(Duration.ofSeconds(60)));
    assertEquals(0, tracker.attemptsFrom("1.2.3.4", Duration.ofSeconds(60)));
    assertEquals(0, tracker.trackedIpCount());
  }

  @Test
  void enforcesCapacityLimitAndLogsWarning() {
    List<String> warnings = new ArrayList<>();
    // Capacity 3 keys, 10s retention
    JoinRateTracker tracker = new JoinRateTracker(clock, 10, 3, warnings::add);

    tracker.recordAttempt(Optional.of("1.1.1.1"));
    tracker.recordAttempt(Optional.of("2.2.2.2"));
    tracker.recordAttempt(Optional.of("3.3.3.3"));

    assertEquals(3, tracker.trackedIpCount());
    assertTrue(warnings.isEmpty());

    // 4th IP cannot be added when full
    tracker.recordAttempt(Optional.of("4.4.4.4"));
    assertEquals(3, tracker.trackedIpCount());
    assertEquals(0, tracker.attemptsFrom("4.4.4.4", Duration.ofSeconds(60)));
    // Global counter still tracked it
    assertEquals(4, tracker.globalAttempts(Duration.ofSeconds(60)));
    assertEquals(1, warnings.size());

    // Existing keys can still record attempts
    tracker.recordAttempt(Optional.of("1.1.1.1"));
    assertEquals(2, tracker.attemptsFrom("1.1.1.1", Duration.ofSeconds(60)));

    // Warning is throttled to at most once per minute
    tracker.recordAttempt(Optional.of("5.5.5.5"));
    assertEquals(1, warnings.size());

    // Advance beyond retention (15 seconds) so expired keys get purged
    clock.advance(Duration.ofSeconds(15));
    tracker.recordAttempt(Optional.of("6.6.6.6"));
    // Capacity cleared previous 3 entries, so 6.6.6.6 was successfully added
    assertEquals(1, tracker.trackedIpCount());
    assertEquals(1, tracker.attemptsFrom("6.6.6.6", Duration.ofSeconds(60)));
  }

  @Test
  void threadSafetyStressTest() throws Exception {
    JoinRateTracker tracker = new JoinRateTracker(clock);
    int threadCount = 8;
    int iterationsPerThread = 500;
    ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    CountDownLatch startLatch = new CountDownLatch(1);
    List<Future<?>> futures = new ArrayList<>();

    for (int t = 0; t < threadCount; t++) {
      int threadId = t;
      futures.add(
          executor.submit(
              () -> {
                startLatch.await();
                for (int i = 0; i < iterationsPerThread; i++) {
                  String ip = "10.0.0." + (threadId % 4);
                  tracker.recordAttempt(Optional.of(ip));
                }
                return null;
              }));
    }

    startLatch.countDown();
    for (Future<?> f : futures) {
      f.get(10, TimeUnit.SECONDS);
    }
    executor.shutdown();

    int expectedTotal = threadCount * iterationsPerThread;
    assertEquals(expectedTotal, tracker.globalAttempts(Duration.ofSeconds(60)));

    int sumIps = 0;
    for (int i = 0; i < 4; i++) {
      sumIps += tracker.attemptsFrom("10.0.0." + i, Duration.ofSeconds(60));
    }
    assertEquals(expectedTotal, sumIps);
  }

  private static final class MutableClock extends Clock {
    private Instant current;

    MutableClock(Instant initial) {
      this.current = initial;
    }

    void advance(Duration duration) {
      current = current.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current;
    }
  }
}
