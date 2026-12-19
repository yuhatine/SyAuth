package com.swiftlogin.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginThrottleTest {

  private MutableClock clock;
  private LoginThrottle.Rules rules;
  private LoginThrottle throttle;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-10-21T00:00:00Z"));
    rules =
        new LoginThrottle.Rules(
            true,
            600,
            2,
            3600,
            new LoginThrottle.ScopeRule(5, 60),
            new LoginThrottle.ScopeRule(15, 120),
            new LoginThrottle.ScopeRule(30, 60));
    throttle = new LoginThrottle(clock, rules);
  }

  @Test
  void locksAtThresholdAndNotBeforeForNameIp() {
    Optional<String> ip = Optional.of("198.51.100.1");

    // 4 failures: not locked
    for (int i = 0; i < 4; i++) {
      throttle.recordFailure("Steve", ip);
      assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Allowed);
    }

    // 5th failure: locks
    throttle.recordFailure("Steve", ip);
    LoginThrottle.Decision decision = throttle.check("Steve", ip);
    assertTrue(decision instanceof LoginThrottle.Decision.Locked);
    LoginThrottle.Decision.Locked locked = (LoginThrottle.Decision.Locked) decision;
    assertEquals(LoginThrottle.Scope.NAME_IP, locked.scope());
    assertEquals(60, locked.remainingSeconds());
  }

  @Test
  void slidingWindowDropsOldFailures() {
    Optional<String> ip = Optional.of("198.51.100.1");

    // 4 failures
    for (int i = 0; i < 4; i++) {
      throttle.recordFailure("Steve", ip);
    }

    // Advance clock past window (600s)
    clock.advance(Duration.ofSeconds(601));

    // 1 more failure: total failures in new window is 1, so not locked
    throttle.recordFailure("Steve", ip);
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void backoffGrowsAndIsCapped() {
    Optional<String> ip = Optional.of("198.51.100.1");

    // 1st lock: base 60s
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", ip);
    }
    LoginThrottle.Decision.Locked l1 = (LoginThrottle.Decision.Locked) throttle.check("Steve", ip);
    assertEquals(60, l1.remainingSeconds());

    // Advance past 1st lock (60s)
    clock.advance(Duration.ofSeconds(61));
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Allowed);

    // 2nd lock: 60 * 2^1 = 120s
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", ip);
    }
    LoginThrottle.Decision.Locked l2 = (LoginThrottle.Decision.Locked) throttle.check("Steve", ip);
    assertEquals(120, l2.remainingSeconds());

    // 3rd lock: 60 * 2^2 = 240s
    clock.advance(Duration.ofSeconds(121));
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", ip);
    }
    LoginThrottle.Decision.Locked l3 = (LoginThrottle.Decision.Locked) throttle.check("Steve", ip);
    assertEquals(240, l3.remainingSeconds());
  }

  @Test
  void lockExpiryRestoresAccess() {
    Optional<String> ip = Optional.of("198.51.100.1");
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", ip);
    }
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Locked);

    clock.advance(Duration.ofSeconds(60));
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void recordSuccessClearsOnlyPair() {
    Optional<String> ip = Optional.of("198.51.100.1");
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", ip);
    }
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Locked);

    throttle.recordSuccess("Steve", ip);
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void unusableIpAppliesNameIpThresholdToNameAlone() {
    Optional<String> unusable = Optional.empty();

    for (int i = 0; i < 4; i++) {
      throttle.recordFailure("Steve", unusable);
      assertTrue(throttle.check("Steve", unusable) instanceof LoginThrottle.Decision.Allowed);
    }

    // 5th failure triggers lock using NAME_IP threshold (5 instead of 30)
    throttle.recordFailure("Steve", unusable);
    LoginThrottle.Decision decision = throttle.check("Steve", unusable);
    assertTrue(decision instanceof LoginThrottle.Decision.Locked);
    LoginThrottle.Decision.Locked locked = (LoginThrottle.Decision.Locked) decision;
    assertEquals(60, locked.remainingSeconds());
  }

  @Test
  void ownerScenarioSeparatesIpFromVictim() {
    Optional<String> attackerIp = Optional.of("198.51.100.99");
    Optional<String> ownerIp = Optional.of("198.51.100.1");

    // Attacker fails 5 times for "Steve"
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", attackerIp);
    }

    // Attacker is locked under NAME_IP
    assertTrue(throttle.check("Steve", attackerIp) instanceof LoginThrottle.Decision.Locked);

    // Real owner on ownerIp is NOT locked under NAME_IP
    assertTrue(throttle.check("Steve", ownerIp) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void ipLockRefusesEntireAddress() {
    Optional<String> ip = Optional.of("198.51.100.1");

    // Fail across multiple names (password spray) up to 15 times
    for (int i = 0; i < 15; i++) {
      throttle.recordFailure("player_" + i, ip);
    }

    assertTrue(throttle.isIpLocked(ip));
    LoginThrottle.Decision decision = throttle.check("anyNewPlayer", ip);
    assertTrue(decision instanceof LoginThrottle.Decision.Locked);
    assertEquals(LoginThrottle.Scope.IP, ((LoginThrottle.Decision.Locked) decision).scope());

    // Unlock IP clears lock
    throttle.unlockIp("198.51.100.1");
    assertFalse(throttle.isIpLocked(ip));
    assertTrue(throttle.check("anyNewPlayer", ip) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void unlockNameClearsLock() {
    Optional<String> ip = Optional.of("198.51.100.1");
    for (int i = 0; i < 5; i++) {
      throttle.recordFailure("Steve", ip);
    }
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Locked);

    throttle.unlockName("Steve");
    assertTrue(throttle.check("Steve", ip) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void purgeExpiredRemovesInactiveEntries() {
    Optional<String> ip = Optional.of("198.51.100.1");
    throttle.recordFailure("Player1", ip);

    // Advance beyond max retention (3600s)
    clock.advance(Duration.ofSeconds(3601));
    throttle.purgeExpired();

    // After purge, entry is gone; failures reset to 0
    for (int i = 0; i < 4; i++) {
      throttle.recordFailure("Player1", ip);
    }
    assertTrue(throttle.check("Player1", ip) instanceof LoginThrottle.Decision.Allowed);
  }

  @Test
  void parallelStressMaintainsThreadSafety() throws Exception {
    int threadCount = 8;
    int opsPerThread = 200;
    ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    CountDownLatch startLatch = new CountDownLatch(1);
    CountDownLatch doneLatch = new CountDownLatch(threadCount);

    for (int t = 0; t < threadCount; t++) {
      final int threadId = t;
      executor.submit(
          () -> {
            try {
              startLatch.await();
              for (int i = 0; i < opsPerThread; i++) {
                String name = "user" + (i % 10);
                Optional<String> ip = Optional.of("10.0.0." + threadId);
                throttle.recordFailure(name, ip);
                throttle.check(name, ip);
                if (i % 20 == 0) {
                  throttle.recordSuccess(name, ip);
                }
              }
            } catch (InterruptedException ignored) {
              Thread.currentThread().interrupt();
            } finally {
              doneLatch.countDown();
            }
          });
    }

    startLatch.countDown();
    assertTrue(doneLatch.await(10, TimeUnit.SECONDS));
    executor.shutdown();
  }

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;
    private final ZoneId zone = ZoneId.of("UTC");

    MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void advance(Duration duration) {
      current.updateAndGet(i -> i.plus(duration));
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }
}
