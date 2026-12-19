package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChallengeHistoryTest {

  private MutableClock clock;
  private ChallengeHistory history;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-03-01T12:00:00Z"));
    history = new ChallengeHistory(clock, Duration.ofMinutes(30), 100);
  }

  @Test
  void recordsAndCountsRecentFailures() {
    String ipKey = "192.168.1.50";
    assertEquals(0, history.recentFailures(ipKey, Duration.ofMinutes(10)));

    history.recordFailure(ipKey);
    clock.advance(Duration.ofMinutes(2));
    history.recordFailure(ipKey);
    clock.advance(Duration.ofMinutes(3));
    history.recordFailure(ipKey);

    assertEquals(3, history.recentFailures(ipKey, Duration.ofMinutes(10)));
    // Window of 4 minutes only covers the last failure (at +5m)
    assertEquals(1, history.recentFailures(ipKey, Duration.ofMinutes(2)));
  }

  @Test
  void slidingWindowExcludesOldFailures() {
    String ipKey = "10.0.0.1";
    history.recordFailure(ipKey);

    clock.advance(Duration.ofMinutes(31));
    assertEquals(0, history.recentFailures(ipKey, Duration.ofMinutes(30)));
  }

  @Test
  void purgeExpiredRemovesStaleEntries() {
    String ipKey = "10.0.0.2";
    history.recordFailure(ipKey);
    assertEquals(1, history.trackedIpCount());

    clock.advance(Duration.ofMinutes(31));
    history.purgeExpired();
    assertEquals(0, history.trackedIpCount());
  }

  @Test
  void respectsMaxCap() {
    ChallengeHistory smallHistory = new ChallengeHistory(clock, Duration.ofMinutes(30), 5);
    for (int i = 0; i < 10; i++) {
      smallHistory.recordFailure("10.0.0." + i);
    }
    assertTrue(smallHistory.trackedIpCount() <= 5);
  }

  @Test
  void nullAndBlankKeysIgnored() {
    history.recordFailure(null);
    history.recordFailure("");
    history.recordFailure("   ");
    assertEquals(0, history.trackedIpCount());
    assertEquals(0, history.recentFailures(null, Duration.ofMinutes(5)));
  }

  private static final class MutableClock extends Clock {
    private Instant current;

    MutableClock(Instant initial) {
      this.current = initial;
    }

    void advance(Duration duration) {
      this.current = this.current.plus(duration);
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current;
    }
  }
}
