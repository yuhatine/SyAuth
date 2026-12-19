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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NameSeriesTrackerTest {

  private MutableClock clock;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-10-21T12:00:00Z"));
  }

  @Test
  void tracksDistinctNamesPerSeriesPerIp() {
    NameSeriesTracker tracker = new NameSeriesTracker(clock);
    Duration window = Duration.ofMinutes(10);

    // First bot from IP 1.2.3.4
    assertEquals(1, tracker.recordAndCount("1.2.3.4", "bot_1", "bot", window));

    // Same bot connects again -> distinct count is still 1
    assertEquals(1, tracker.recordAndCount("1.2.3.4", "bot_1", "bot", window));

    // Second distinct bot
    assertEquals(2, tracker.recordAndCount("1.2.3.4", "bot_2", "bot", window));

    // Third distinct bot
    assertEquals(3, tracker.recordAndCount("1.2.3.4", "bot_3", "bot", window));

    // Different IP with same series is tracked independently
    assertEquals(1, tracker.recordAndCount("5.6.7.8", "bot_1", "bot", window));

    // Different series on first IP is tracked independently
    assertEquals(1, tracker.recordAndCount("1.2.3.4", "spam_1", "spam", window));
  }

  @Test
  void slidingWindowExpiry() {
    NameSeriesTracker tracker = new NameSeriesTracker(clock);
    Duration window = Duration.ofSeconds(30);

    assertEquals(1, tracker.recordAndCount("1.2.3.4", "bot_1", "bot", window));

    // Advance 20 seconds, record bot_2
    clock.advance(Duration.ofSeconds(20));
    assertEquals(2, tracker.recordAndCount("1.2.3.4", "bot_2", "bot", window));

    // Advance 15 seconds (total 35s since bot_1). bot_1 has expired from 30s window
    clock.advance(Duration.ofSeconds(15));
    // Recording bot_3 should now see bot_2 and bot_3 (count = 2)
    assertEquals(2, tracker.recordAndCount("1.2.3.4", "bot_3", "bot", window));
  }

  @Test
  void handlesCapacityLimitAndPurge() {
    List<String> warnings = new ArrayList<>();
    // Capacity of 2 IP keys, 1 minute retention
    NameSeriesTracker tracker =
        new NameSeriesTracker(clock, Duration.ofMinutes(1), 2, warnings::add);
    Duration window = Duration.ofSeconds(30);

    assertEquals(1, tracker.recordAndCount("1.1.1.1", "bot_1", "bot", window));
    assertEquals(1, tracker.recordAndCount("2.2.2.2", "bot_1", "bot", window));
    assertEquals(2, tracker.trackedIpCount());
    assertTrue(warnings.isEmpty());

    // 3rd IP cannot be added when full
    assertEquals(0, tracker.recordAndCount("3.3.3.3", "bot_1", "bot", window));
    assertEquals(2, tracker.trackedIpCount());
    assertEquals(1, warnings.size());

    // Existing IP can still be updated
    assertEquals(2, tracker.recordAndCount("1.1.1.1", "bot_2", "bot", window));

    // Advance past retention
    clock.advance(Duration.ofMinutes(2));
    // New IP can now be tracked
    assertEquals(1, tracker.recordAndCount("4.4.4.4", "bot_1", "bot", window));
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
