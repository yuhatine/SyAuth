package com.swiftlogin.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SessionStoreTest {

  private MutableClock clock;
  private SessionStore store;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-10-21T00:00:00Z"));
    store = new SessionStore(clock);
  }

  @Test
  void restoresInsideWindow() {
    store.remember("Steve", "198.51.100.1", Duration.ofMinutes(10));

    clock.advance(Duration.ofMinutes(9));
    assertTrue(store.tryRestore("steve", "198.51.100.1"));
    assertTrue(store.tryRestore("Steve", "198.51.100.1")); // does not consume session
  }

  @Test
  void failsWhenExpired() {
    store.remember("Steve", "198.51.100.1", Duration.ofMinutes(10));

    clock.advance(Duration.ofMinutes(10));
    assertFalse(store.tryRestore("Steve", "198.51.100.1"));
  }

  @Test
  void failsOnIpMismatch() {
    store.remember("Steve", "198.51.100.1", Duration.ofMinutes(10));
    assertFalse(store.tryRestore("Steve", "198.51.100.2"));
  }

  @Test
  void invalidationRemovesSession() {
    store.remember("Steve", "198.51.100.1", Duration.ofMinutes(10));
    assertTrue(store.tryRestore("Steve", "198.51.100.1"));

    store.invalidate("steve");
    assertFalse(store.tryRestore("Steve", "198.51.100.1"));
  }

  @Test
  void purgeExpiredCleansUp() {
    store.remember("Player1", "10.0.0.1", Duration.ofMinutes(5));
    store.remember("Player2", "10.0.0.2", Duration.ofMinutes(15));

    clock.advance(Duration.ofMinutes(6));
    store.purgeExpired();

    assertEquals(1, store.size());
    assertFalse(store.tryRestore("Player1", "10.0.0.1"));
    assertTrue(store.tryRestore("Player2", "10.0.0.2"));
  }

  @Test
  void enforcesCapacityLimitByPurgingExpiredFirst() {
    // Fill up to MAX_ENTRIES with short timeout
    for (int i = 0; i < SessionStore.MAX_ENTRIES; i++) {
      store.remember("player" + i, "10.0.0.1", Duration.ofSeconds(5));
    }
    assertEquals(SessionStore.MAX_ENTRIES, store.size());

    // Before expiry, adding a new entry drops it because it's full
    store.remember("overflowPlayer", "10.0.0.2", Duration.ofMinutes(10));
    assertFalse(store.tryRestore("overflowPlayer", "10.0.0.2"));

    // Advance clock past the 5 seconds timeout
    clock.advance(Duration.ofSeconds(6));

    // Now adding an entry purges expired and succeeds
    store.remember("newPlayer", "10.0.0.3", Duration.ofMinutes(10));
    assertTrue(store.tryRestore("newPlayer", "10.0.0.3"));
  }

  @Test
  void concurrentAccessMaintainsConsistency() throws Exception {
    int threadCount = 8;
    int opsPerThread = 500;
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
                String name = "p_" + threadId + "_" + i;
                store.remember(name, "192.168.1." + threadId, Duration.ofMinutes(5));
                store.tryRestore(name, "192.168.1." + threadId);
                if (i % 5 == 0) {
                  store.invalidate(name);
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
