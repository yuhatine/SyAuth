package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AttackModeTest {

  private MutableClock clock;
  private JoinRateTracker tracker;
  private AttackMode attackMode;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-03-01T12:00:00Z"));
    tracker = new JoinRateTracker(clock);
    attackMode = new AttackMode(clock);
  }

  @Test
  void triggersWhenThresholdReached() {
    List<AttackMode.Transition> transitions = new ArrayList<>();
    attackMode.addListener((t, m, rate) -> transitions.add(t));

    assertFalse(attackMode.isActive());
    assertEquals(Optional.empty(), attackMode.since());

    // Record 19 joins (below trigger of 20)
    for (int i = 0; i < 19; i++) {
      tracker.recordAttempt(Optional.of("192.168.1." + i));
    }
    attackMode.check(tracker, 20, 60);
    assertFalse(attackMode.isActive());
    assertTrue(transitions.isEmpty());

    // 20th join hits trigger
    tracker.recordAttempt(Optional.of("192.168.1.19"));
    attackMode.check(tracker, 20, 60);

    assertTrue(attackMode.isActive());
    assertEquals(Optional.of(clock.instant()), attackMode.since());
    assertEquals(List.of(AttackMode.Transition.ATTACK_STARTED), transitions);
  }

  @Test
  void repeatedTriggersDoNotFireTwice() {
    AtomicInteger triggerCount = new AtomicInteger();
    attackMode.addListener(
        (t, m, rate) -> {
          if (t == AttackMode.Transition.ATTACK_STARTED) {
            triggerCount.incrementAndGet();
          }
        });

    for (int i = 0; i < 25; i++) {
      tracker.recordAttempt(Optional.of("10.0.0." + i));
    }
    attackMode.check(tracker, 20, 60);
    assertEquals(1, triggerCount.get());
    Instant initialSince = attackMode.since().orElseThrow();

    // Still above trigger
    clock.advance(Duration.ofSeconds(2));
    for (int i = 0; i < 5; i++) {
      tracker.recordAttempt(Optional.of("10.0.1." + i));
    }
    attackMode.check(tracker, 20, 60);

    assertEquals(1, triggerCount.get());
    assertEquals(initialSince, attackMode.since().orElseThrow());
  }

  @Test
  void cooldownTurnsOffAfterDurationBelowHalfTrigger() {
    List<AttackMode.Transition> transitions = new ArrayList<>();
    attackMode.addListener((t, m, rate) -> transitions.add(t));

    for (int i = 0; i < 20; i++) {
      tracker.recordAttempt(Optional.of("10.0.0." + i));
    }
    attackMode.check(tracker, 20, 30);
    assertTrue(attackMode.isActive());

    // Advance clock past 10s so previous attempts expire from 10s window
    clock.advance(Duration.ofSeconds(11));
    // Rate is now 0 (<= half trigger of 10)
    attackMode.check(tracker, 20, 30);
    // Cooldown just started; still active
    assertTrue(attackMode.isActive());

    // Advance 15s (total 15s below half trigger, less than 30s cooldown)
    clock.advance(Duration.ofSeconds(15));
    attackMode.check(tracker, 20, 30);
    assertTrue(attackMode.isActive());

    // Advance another 16s (total > 30s)
    clock.advance(Duration.ofSeconds(16));
    attackMode.check(tracker, 20, 30);

    assertFalse(attackMode.isActive());
    assertEquals(Optional.empty(), attackMode.since());
    assertEquals(
        List.of(AttackMode.Transition.ATTACK_STARTED, AttackMode.Transition.ATTACK_ENDED),
        transitions);
  }

  @Test
  void spikeEndsCooldownEarlyAndResetsTimer() {
    List<AttackMode.Transition> transitions = new ArrayList<>();
    attackMode.addListener((t, m, rate) -> transitions.add(t));

    // Trigger attack mode
    for (int i = 0; i < 20; i++) {
      tracker.recordAttempt(Optional.of("10.0.0." + i));
    }
    attackMode.check(tracker, 20, 30);
    assertTrue(attackMode.isActive());

    // Drop below half (10s expire)
    clock.advance(Duration.ofSeconds(11));
    attackMode.check(tracker, 20, 30); // below-half timer starts

    // 20 seconds into 30s cooldown, a new burst arrives (15 joins: > half of 10, < trigger of 20)
    clock.advance(Duration.ofSeconds(20));
    for (int i = 0; i < 15; i++) {
      tracker.recordAttempt(Optional.of("10.0.2." + i));
    }
    attackMode.check(tracker, 20, 30);
    assertTrue(attackMode.isActive()); // Resets below-half timer!

    // Advance 15s (burst expired from 10s window)
    clock.advance(Duration.ofSeconds(11));
    attackMode.check(tracker, 20, 30); // Fresh below-half timer starts

    // Advance 29s (not yet 30s)
    clock.advance(Duration.ofSeconds(29));
    attackMode.check(tracker, 20, 30);
    assertTrue(attackMode.isActive());

    // Finish 30s
    clock.advance(Duration.ofSeconds(2));
    attackMode.check(tracker, 20, 30);
    assertFalse(attackMode.isActive());
  }

  @Test
  void lockdownPrecedenceAndManualToggle() {
    List<AttackMode.Transition> transitions = new ArrayList<>();
    attackMode.addListener((t, m, rate) -> transitions.add(t));

    assertFalse(attackMode.isActive());
    assertFalse(attackMode.isLockdown());

    attackMode.setLockdown(true);
    assertTrue(attackMode.isActive());
    assertTrue(attackMode.isLockdown());
    assertEquals(Optional.of(clock.instant()), attackMode.since());

    // Even with 0 joins and 1 hour elapsed, lockdown holds
    clock.advance(Duration.ofHours(1));
    attackMode.check(tracker, 20, 30);
    assertTrue(attackMode.isActive());
    assertTrue(attackMode.isLockdown());

    attackMode.setLockdown(false);
    assertFalse(attackMode.isActive());
    assertFalse(attackMode.isLockdown());
    assertEquals(Optional.empty(), attackMode.since());

    assertEquals(
        List.of(AttackMode.Transition.LOCKDOWN_ENGAGED, AttackMode.Transition.LOCKDOWN_DISENGAGED),
        transitions);
  }

  @Test
  void threadSafetyUnderConcurrentChecksAndToggles() throws InterruptedException {
    int threadCount = 8;
    ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    CountDownLatch latch = new CountDownLatch(1);
    AtomicInteger exceptions = new AtomicInteger();

    for (int t = 0; t < threadCount; t++) {
      final int threadId = t;
      executor.submit(
          () -> {
            try {
              latch.await();
              for (int i = 0; i < 200; i++) {
                if (threadId % 2 == 0) {
                  tracker.recordAttempt(Optional.of("192.168.0." + (i % 50)));
                  attackMode.check(tracker, 20, 60);
                } else {
                  attackMode.isActive();
                  if (i == 50) {
                    attackMode.setLockdown(true);
                  } else if (i == 150) {
                    attackMode.setLockdown(false);
                  }
                }
              }
            } catch (Throwable e) {
              exceptions.incrementAndGet();
            }
          });
    }

    latch.countDown();
    executor.shutdown();
    assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
    assertEquals(0, exceptions.get());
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
