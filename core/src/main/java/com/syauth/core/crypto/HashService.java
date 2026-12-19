package com.syauth.core.crypto;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Asynchronous hashing service backed by a bounded thread pool.
 *
 * <p>All methods taking {@code char[] password} take ownership of the array and guarantee that it
 * will be overwritten with zeros upon completion, whether the operation succeeded, failed with an
 * error, or was rejected due to saturation.
 */
public final class HashService implements AutoCloseable {

  public static final int DEFAULT_QUEUE_SIZE = 32;

  private final PasswordHasher hasher;
  private final ThreadPoolExecutor executor;

  public HashService(PasswordHasher hasher) {
    this(hasher, 0, DEFAULT_QUEUE_SIZE);
  }

  public HashService(PasswordHasher hasher, int threads, int queueSize) {
    this.hasher = Objects.requireNonNull(hasher, "hasher cannot be null");
    if (queueSize <= 0) {
      throw new IllegalArgumentException("queueSize must be positive");
    }

    int effectiveThreads =
        threads > 0
            ? threads
            : Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors() / 2));

    this.executor =
        new ThreadPoolExecutor(
            effectiveThreads,
            effectiveThreads,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(queueSize),
            new ThreadFactory() {
              private final AtomicInteger threadIndex = new AtomicInteger(1);

              @Override
              public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "syauth-hash-" + threadIndex.getAndIncrement());
                thread.setDaemon(true);
                return thread;
              }
            },
            new ThreadPoolExecutor.AbortPolicy());
  }

  public PasswordHasher hasher() {
    return hasher;
  }

  /**
   * Hashes a password asynchronously. Takes ownership of the password array and zeroes it when
   * finished or rejected.
   *
   * @param password password characters (zeroed after use)
   * @return future completing with {@link Outcome}
   */
  public CompletableFuture<Outcome<String>> hash(char[] password) {
    Objects.requireNonNull(password, "password cannot be null");
    CompletableFuture<Outcome<String>> future = new CompletableFuture<>();
    try {
      executor.execute(
          () -> {
            Outcome<String> outcome;
            try {
              outcome = new Outcome.Ok<>(hasher.hash(password));
            } catch (Throwable t) {
              outcome = new Outcome.Error<>(t);
            } finally {
              // Zero the password before the future can be completed so no caller ever observes
              // a non-zeroed array after the outcome is visible.
              Arrays.fill(password, '\0');
            }
            future.complete(outcome);
          });
    } catch (RejectedExecutionException e) {
      Arrays.fill(password, '\0');
      future.complete(new Outcome.Busy<>());
    }
    return future;
  }

  /**
   * Verifies a password asynchronously. Takes ownership of the password array and zeroes it when
   * finished or rejected.
   *
   * @param password password characters (zeroed after use)
   * @param phc PHC hash string
   * @return future completing with {@link Outcome}
   */
  public CompletableFuture<Outcome<Boolean>> verify(char[] password, String phc) {
    Objects.requireNonNull(password, "password cannot be null");
    Objects.requireNonNull(phc, "phc cannot be null");
    CompletableFuture<Outcome<Boolean>> future = new CompletableFuture<>();
    try {
      executor.execute(
          () -> {
            Outcome<Boolean> outcome;
            try {
              outcome = new Outcome.Ok<>(hasher.verify(password, phc));
            } catch (Throwable t) {
              outcome = new Outcome.Error<>(t);
            } finally {
              Arrays.fill(password, '\0');
            }
            future.complete(outcome);
          });
    } catch (RejectedExecutionException e) {
      Arrays.fill(password, '\0');
      future.complete(new Outcome.Busy<>());
    }
    return future;
  }

  public boolean needsRehash(String phc) {
    return hasher.needsRehash(phc);
  }

  @Override
  public void close() {
    executor.shutdown();
    try {
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
        executor.shutdownNow();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      executor.shutdownNow();
    }
  }
}
