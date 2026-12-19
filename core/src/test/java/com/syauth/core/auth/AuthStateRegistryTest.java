package com.swiftlogin.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuthStateRegistryTest {

  private AuthStateRegistry registry;

  @BeforeEach
  void setUp() {
    registry = new AuthStateRegistry();
  }

  @Test
  void basicOperationsTrackStateCorrectly() {
    assertFalse(registry.isAuthenticated("Steve"));
    assertEquals(Optional.empty(), registry.get("Steve"));

    registry.set("Steve", AuthState.UNAUTHENTICATED_REGISTERED);
    assertFalse(registry.isAuthenticated("Steve"));
    assertEquals(Optional.of(AuthState.UNAUTHENTICATED_REGISTERED), registry.get("steve"));

    registry.set("sTeVe", AuthState.AUTHENTICATED);
    assertTrue(registry.isAuthenticated("STEVE"));
    assertEquals(Optional.of(AuthState.AUTHENTICATED), registry.get("Steve"));

    registry.remove("STEVE");
    assertFalse(registry.isAuthenticated("steve"));
    assertEquals(Optional.empty(), registry.get("steve"));
  }

  @Test
  void nullHandlingReturnsSafeDefaults() {
    assertFalse(registry.isAuthenticated(null));
    assertEquals(Optional.empty(), registry.get(null));
    registry.remove(null);
  }

  @Test
  void parallelStressTestMaintainsConsistency() throws Exception {
    int threadCount = 10;
    int iterationsPerThread = 500;
    ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    CountDownLatch startLatch = new CountDownLatch(1);
    CountDownLatch doneLatch = new CountDownLatch(threadCount);
    AtomicInteger errors = new AtomicInteger(0);

    for (int t = 0; t < threadCount; t++) {
      final int threadId = t;
      executor.submit(
          () -> {
            try {
              startLatch.await();
              for (int i = 0; i < iterationsPerThread; i++) {
                String key = "player_" + (i % 20);
                if (threadId % 2 == 0) {
                  registry.set(key, AuthState.AUTHENTICATED);
                  if (!registry.isAuthenticated(key)) {
                    // Another thread might have overwritten or removed it
                  }
                } else {
                  registry.set(key, AuthState.UNAUTHENTICATED_NEW);
                }
                registry.get(key);
                if (i % 5 == 0) {
                  registry.remove(key);
                }
              }
            } catch (Throwable ex) {
              errors.incrementAndGet();
            } finally {
              doneLatch.countDown();
            }
          });
    }

    startLatch.countDown();
    assertTrue(doneLatch.await(10, TimeUnit.SECONDS));
    executor.shutdown();
    assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
    assertEquals(0, errors.get());
  }
}
