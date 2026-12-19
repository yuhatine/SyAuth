package com.swiftlogin.platform.paper.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FailedAttemptTrackerTest {

  private FailedAttemptTracker tracker;

  @BeforeEach
  void setUp() {
    tracker = new FailedAttemptTracker();
  }

  @Test
  void tracksFailedAttemptsPerCaseInsensitiveName() {
    assertEquals(0, tracker.get("Steve"));

    assertEquals(1, tracker.incrementAndGet("Steve"));
    assertEquals(2, tracker.incrementAndGet("steve"));
    assertEquals(3, tracker.incrementAndGet("STEVE"));
    assertEquals(3, tracker.get("sTeVe"));

    assertEquals(1, tracker.incrementAndGet("Alex"));
    assertEquals(3, tracker.get("Steve"));
    assertEquals(1, tracker.get("Alex"));

    tracker.reset("steve");
    assertEquals(0, tracker.get("Steve"));
    assertEquals(1, tracker.get("Alex"));
  }

  @Test
  void clearWipesAllCounts() {
    tracker.incrementAndGet("Steve");
    tracker.incrementAndGet("Alex");
    tracker.clear();
    assertEquals(0, tracker.get("Steve"));
    assertEquals(0, tracker.get("Alex"));
  }

  @Test
  void nullHandling() {
    assertThrows(NullPointerException.class, () -> tracker.incrementAndGet(null));
    assertEquals(0, tracker.get(null));
    tracker.reset(null);
  }
}
