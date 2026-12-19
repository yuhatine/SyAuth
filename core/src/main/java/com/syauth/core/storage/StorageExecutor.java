package com.swiftlogin.core.storage;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Single-threaded executor that serializes all database access and owns the {@link
 * AccountRepository}.
 */
public final class StorageExecutor implements AutoCloseable {

  private final AccountRepository repository;
  private final ExecutorService executor;

  public StorageExecutor(AccountRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository cannot be null");
    this.executor =
        Executors.newSingleThreadExecutor(
            new ThreadFactory() {
              @Override
              public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "swiftlogin-storage");
                thread.setDaemon(true);
                return thread;
              }
            });
  }

  public AccountRepository repository() {
    return repository;
  }

  public <T> CompletableFuture<T> submit(Callable<T> task) {
    Objects.requireNonNull(task, "task cannot be null");
    CompletableFuture<T> future = new CompletableFuture<>();
    try {
      executor.submit(
          () -> {
            try {
              T result = task.call();
              future.complete(result);
            } catch (StorageException e) {
              future.completeExceptionally(e);
            } catch (Throwable t) {
              future.completeExceptionally(new StorageException("Storage operation failed", t));
            }
          });
    } catch (Exception e) {
      future.completeExceptionally(
          new StorageException("Failed to submit storage task (executor may be shut down)", e));
    }
    return future;
  }

  @Override
  public void close() {
    try {
      executor.submit(repository::close);
    } catch (Exception ignored) {
      // If executor was already closed or cannot accept tasks, close in fallback
    }
    executor.shutdown();
    try {
      if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
        executor.shutdownNow();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      executor.shutdownNow();
    } finally {
      repository.close();
    }
  }
}
