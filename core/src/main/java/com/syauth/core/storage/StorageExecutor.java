package com.syauth.core.storage;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Single-threaded executor that serializes all database access and owns the underlying storage
 * resource(s) it closes on shutdown.
 */
public final class StorageExecutor implements AutoCloseable {

  private final AutoCloseable resource;
  private final ExecutorService executor;

  public StorageExecutor(AccountRepository repository) {
    this((AutoCloseable) repository);
  }

  /**
   * Creates an executor that closes the given resource when shut down.
   *
   * @param resource repository, session store, or composite handle to close
   */
  public StorageExecutor(AutoCloseable resource) {
    this.resource = Objects.requireNonNull(resource, "resource cannot be null");
    this.executor =
        Executors.newSingleThreadExecutor(
            new ThreadFactory() {
              @Override
              public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "syauth-storage");
                thread.setDaemon(true);
                return thread;
              }
            });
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
      executor.submit(this::closeResource);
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
      closeResource();
    }
  }

  private void closeResource() {
    try {
      resource.close();
    } catch (Exception ignored) {
      // best-effort close during shutdown
    }
  }
}
