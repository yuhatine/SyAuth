package com.swiftlogin.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class HashServiceTest {

  private final HashParams fastParams = new HashParams(64, 1, 1, 16, 32);

  @Test
  void hashAndVerifyAsyncCompletesWithOk() throws Exception {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    try (HashService service = new HashService(hasher, 1, 4)) {
      char[] password = "Password123".toCharArray();
      Outcome<String> hashOutcome = service.hash(password).get();
      assertInstanceOf(Outcome.Ok.class, hashOutcome);

      String phc = ((Outcome.Ok<String>) hashOutcome).value();
      assertTrue(phc.startsWith("$argon2id$v=19$"));

      Outcome<Boolean> verifyOutcome = service.verify("Password123".toCharArray(), phc).get();
      assertInstanceOf(Outcome.Ok.class, verifyOutcome);
      assertTrue(((Outcome.Ok<Boolean>) verifyOutcome).value());
    }
  }

  @Test
  void passwordArrayIsZeroedAfterSuccessfulHash() throws Exception {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    try (HashService service = new HashService(hasher, 1, 4)) {
      char[] password = "SensitivePassword".toCharArray();
      char[] expectedZeros = new char[password.length];

      service.hash(password).get();

      assertArrayEquals(expectedZeros, password);
    }
  }

  @Test
  void passwordArrayIsZeroedAfterErrorInHasher() throws Exception {
    PasswordHasher throwingHasher =
        new PasswordHasher() {
          @Override
          public String hash(char[] password) {
            throw new RuntimeException("Simulated hashing error");
          }

          @Override
          public boolean verify(char[] password, String phc) {
            return false;
          }

          @Override
          public boolean needsRehash(String phc) {
            return false;
          }
        };

    try (HashService service = new HashService(throwingHasher, 1, 4)) {
      char[] password = "SensitivePassword".toCharArray();
      char[] expectedZeros = new char[password.length];

      Outcome<String> outcome = service.hash(password).get();
      assertInstanceOf(Outcome.Error.class, outcome);
      assertArrayEquals(expectedZeros, password);
    }
  }

  @Test
  void passwordArrayIsZeroedAndBusyReturnedWhenPoolSaturated() throws Exception {
    CountDownLatch workerOccupiedLatch = new CountDownLatch(1);
    CountDownLatch releaseWorkerLatch = new CountDownLatch(1);

    PasswordHasher blockingHasher =
        new PasswordHasher() {
          @Override
          public String hash(char[] password) {
            workerOccupiedLatch.countDown();
            try {
              releaseWorkerLatch.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return "$argon2id$...";
          }

          @Override
          public boolean verify(char[] password, String phc) {
            return false;
          }

          @Override
          public boolean needsRehash(String phc) {
            return false;
          }
        };

    // 1 worker thread, queue size 1 -> capacity for at most 2 tasks (1 running, 1 queued)
    try (HashService service = new HashService(blockingHasher, 1, 1)) {
      // Task 1: blocks the worker
      CompletableFuture<Outcome<String>> task1 = service.hash("task1".toCharArray());
      workerOccupiedLatch.await();

      // Task 2: fills the queue (queue capacity 1)
      CompletableFuture<Outcome<String>> task2 = service.hash("task2".toCharArray());

      // Task 3: queue is full, must be rejected immediately with Busy
      char[] task3Password = "task3secret".toCharArray();
      char[] expectedZeros = new char[task3Password.length];

      CompletableFuture<Outcome<String>> task3 = service.hash(task3Password);

      // Verify task3 completes with Busy immediately without blocking
      Outcome<String> task3Outcome = task3.get();
      assertInstanceOf(Outcome.Busy.class, task3Outcome);
      assertArrayEquals(expectedZeros, task3Password);

      // Release worker so tasks 1 and 2 finish
      releaseWorkerLatch.countDown();
      assertInstanceOf(Outcome.Ok.class, task1.get());
      assertInstanceOf(Outcome.Ok.class, task2.get());
    }
  }
}
