package com.swiftlogin.core.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.swiftlogin.core.account.NewAccount;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StorageExecutorTest {

  @Test
  void runsTasksOnDedicatedNamedDaemonThread(@TempDir Path tempDir) throws Exception {
    Path dbFile = tempDir.resolve("test.db");
    SqliteAccountRepository repo = new SqliteAccountRepository(dbFile);
    try (StorageExecutor executor = new StorageExecutor(repo)) {
      AtomicReference<String> threadName = new AtomicReference<>();
      AtomicReference<Boolean> isDaemon = new AtomicReference<>();

      executor
          .submit(
              () -> {
                threadName.set(Thread.currentThread().getName());
                isDaemon.set(Thread.currentThread().isDaemon());
                return null;
              })
          .get();

      assertEquals("swiftlogin-storage", threadName.get());
      assertTrue(isDaemon.get());
    }
  }

  @Test
  void tenConcurrentSubmitCallsFromDifferentThreadsCompleteConsistently(@TempDir Path tempDir)
      throws Exception {
    Path dbFile = tempDir.resolve("test.db");
    SqliteAccountRepository repo = new SqliteAccountRepository(dbFile);
    try (StorageExecutor executor = new StorageExecutor(repo)) {
      int count = 10;
      List<CompletableFuture<Boolean>> futures = new ArrayList<>();
      CountDownLatch readyLatch = new CountDownLatch(count);
      CountDownLatch startLatch = new CountDownLatch(1);

      CountDownLatch submittedLatch = new CountDownLatch(count);
      for (int i = 0; i < count; i++) {
        final int index = i;
        Thread clientThread =
            new Thread(
                () -> {
                  readyLatch.countDown();
                  try {
                    startLatch.await();
                    CompletableFuture<Boolean> future =
                        executor.submit(
                            () ->
                                repo.insert(
                                    new NewAccount(
                                        "user" + index,
                                        "User" + index,
                                        "hash" + index,
                                        1700000000000L + index,
                                        "127.0.0.1")));
                    synchronized (futures) {
                      futures.add(future);
                    }
                    submittedLatch.countDown();
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  }
                });
        clientThread.start();
      }

      readyLatch.await();
      startLatch.countDown();
      submittedLatch.await();

      List<CompletableFuture<Boolean>> snapshot;
      synchronized (futures) {
        snapshot = List.copyOf(futures);
      }
      assertEquals(count, snapshot.size());
      CompletableFuture.allOf(snapshot.toArray(new CompletableFuture<?>[0])).get();

      for (CompletableFuture<Boolean> f : snapshot) {
        assertTrue(f.get());
      }

      for (int i = 0; i < count; i++) {
        assertTrue(repo.findByNameLower("user" + i).isPresent());
      }
    }
  }

  @Test
  void exceptionDuringExecutionCompletesExceptionallyWithStorageException(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    SqliteAccountRepository repo = new SqliteAccountRepository(dbFile);
    try (StorageExecutor executor = new StorageExecutor(repo)) {
      CompletableFuture<Void> future =
          executor.submit(
              () -> {
                throw new IllegalStateException("Test exception");
              });

      ExecutionException ex = assertThrows(ExecutionException.class, future::get);
      assertTrue(ex.getCause() instanceof StorageException);
    }
  }

  @Test
  void closeShutsDownExecutorAndClosesRepository(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    SqliteAccountRepository repo = new SqliteAccountRepository(dbFile);
    StorageExecutor executor = new StorageExecutor(repo);

    executor.close();

    // Subsequent submit fails exceptionally
    CompletableFuture<String> future = executor.submit(() -> "after close");
    ExecutionException ex = assertThrows(ExecutionException.class, future::get);
    assertTrue(ex.getCause() instanceof StorageException);

    // Repository connection is closed
    assertThrows(StorageException.class, () -> repo.findByNameLower("test"));
  }
}
