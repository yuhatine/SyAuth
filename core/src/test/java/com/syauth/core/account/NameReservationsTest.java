package com.swiftlogin.core.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NameReservationsTest {

  private NameReservations reservations;

  @BeforeEach
  void setUp() {
    reservations = new NameReservations();
  }

  @Test
  void reserveAndReleaseLifecycle() {
    UUID uuid1 = UUID.randomUUID();
    UUID uuid2 = UUID.randomUUID();

    assertFalse(reservations.isReserved("Steve"));
    assertEquals(Optional.empty(), reservations.holder("Steve"));

    assertTrue(reservations.reserve("Steve", uuid1));
    assertTrue(reservations.isReserved("steve"));
    assertEquals(Optional.of(uuid1), reservations.holder("sTeVe"));

    // Second reservation for same case-variant name fails
    assertFalse(reservations.reserve("STEVE", uuid2));

    // Release with wrong UUID fails and preserves reservation
    assertFalse(reservations.release("Steve", uuid2));
    assertTrue(reservations.isReserved("Steve"));

    // Release with matching UUID succeeds
    assertTrue(reservations.release("steve", uuid1));
    assertFalse(reservations.isReserved("Steve"));
    assertEquals(Optional.empty(), reservations.holder("Steve"));
  }

  @Test
  void concurrentReservationsAllowExactlyOneWinner() throws Exception {
    int threadCount = 20;
    ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    CountDownLatch readyLatch = new CountDownLatch(threadCount);
    CountDownLatch startLatch = new CountDownLatch(1);
    CountDownLatch doneLatch = new CountDownLatch(threadCount);
    AtomicInteger winners = new AtomicInteger(0);

    for (int i = 0; i < threadCount; i++) {
      UUID candidate = UUID.randomUUID();
      executor.submit(
          () -> {
            readyLatch.countDown();
            try {
              startLatch.await();
              if (reservations.reserve("ContestedName", candidate)) {
                winners.incrementAndGet();
              }
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            } finally {
              doneLatch.countDown();
            }
          });
    }

    readyLatch.await();
    startLatch.countDown();
    assertTrue(doneLatch.await(10, TimeUnit.SECONDS));
    executor.shutdown();
    assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));

    assertEquals(1, winners.get());
    assertTrue(reservations.isReserved("contestedname"));
  }
}
