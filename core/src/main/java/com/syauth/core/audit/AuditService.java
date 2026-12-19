package com.swiftlogin.core.audit;

import com.swiftlogin.core.storage.AccountRepository;
import com.swiftlogin.core.storage.StorageExecutor;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * High-performance, non-blocking audit logging service with bounded in-memory buffering.
 *
 * <p>Recording audit events is non-blocking and never throws exceptions to callers. If the buffer
 * reaches capacity, the oldest events are dropped to prevent memory exhaustion and server stalls.
 */
public final class AuditService {

  public static final int MAX_QUEUE_CAPACITY = 10_000;
  private static final long WARN_INTERVAL_MILLIS = 60_000L;

  private final AccountRepository repository;
  private final StorageExecutor storageExecutor;
  private final Clock clock;
  private final boolean enabled;
  private final boolean storeIp;
  private final Logger logger;

  private final ConcurrentLinkedQueue<AuditEvent> queue = new ConcurrentLinkedQueue<>();
  private final AtomicInteger queueSize = new AtomicInteger(0);
  private final AtomicInteger droppedCount = new AtomicInteger(0);
  private final AtomicLong lastDropWarnAtMillis = new AtomicLong(0);
  private final AtomicLong lastWriteWarnAtMillis = new AtomicLong(0);

  public AuditService(
      AccountRepository repository,
      StorageExecutor storageExecutor,
      Clock clock,
      boolean enabled,
      boolean storeIp) {
    this(
        repository,
        storageExecutor,
        clock,
        enabled,
        storeIp,
        Logger.getLogger(AuditService.class.getName()));
  }

  public AuditService(
      AccountRepository repository,
      StorageExecutor storageExecutor,
      Clock clock,
      boolean enabled,
      boolean storeIp,
      Logger logger) {
    this.repository = Objects.requireNonNull(repository, "repository cannot be null");
    this.storageExecutor =
        Objects.requireNonNull(storageExecutor, "storageExecutor cannot be null");
    this.clock = clock != null ? clock : Clock.systemUTC();
    this.enabled = enabled;
    this.storeIp = storeIp;
    this.logger = logger != null ? logger : Logger.getLogger(AuditService.class.getName());
  }

  public boolean isEnabled() {
    return enabled;
  }

  public int queueSize() {
    return queueSize.get();
  }

  public int totalDropped() {
    return droppedCount.get();
  }

  /**
   * Enqueues an audit event asynchronously without blocking.
   *
   * <p>This method never throws exceptions. If the buffer is full, the oldest event is dropped.
   *
   * @param event audit event to record
   */
  public void record(AuditEvent event) {
    if (!enabled || event == null) {
      return;
    }
    try {
      AuditEvent effectiveEvent = event;
      if (!storeIp && event.ip() != null) {
        effectiveEvent =
            new AuditEvent(event.at(), event.type(), event.nameLower(), null, event.detail());
      }

      while (queueSize.get() >= MAX_QUEUE_CAPACITY) {
        if (queue.poll() != null) {
          queueSize.decrementAndGet();
          droppedCount.incrementAndGet();
          warnDropRateLimited();
        } else {
          break;
        }
      }

      queue.offer(effectiveEvent);
      queueSize.incrementAndGet();
    } catch (Throwable t) {
      // Must never throw to caller
    }
  }

  private void warnDropRateLimited() {
    long now = clock.millis();
    long last = lastDropWarnAtMillis.get();
    if (now - last >= WARN_INTERVAL_MILLIS && lastDropWarnAtMillis.compareAndSet(last, now)) {
      int count = droppedCount.getAndSet(0);
      if (count > 0) {
        logger.warning(
            "Audit log buffer is saturated; dropped "
                + count
                + " oldest events in the last minute");
      }
    }
  }

  private void warnWriteFailureRateLimited(String message) {
    long now = clock.millis();
    long last = lastWriteWarnAtMillis.get();
    if (now - last >= WARN_INTERVAL_MILLIS && lastWriteWarnAtMillis.compareAndSet(last, now)) {
      logger.warning("Failed to flush audit log batch to database: " + message);
    }
  }

  /**
   * Flushes all currently queued audit events to the database in a single batch.
   *
   * @return future completing when the flush task finishes
   */
  public CompletableFuture<Void> flushBatch() {
    if (!enabled || queueSize.get() == 0) {
      return CompletableFuture.completedFuture(null);
    }

    List<AuditEvent> batch = new ArrayList<>();
    AuditEvent ev;
    while ((ev = queue.poll()) != null) {
      queueSize.decrementAndGet();
      batch.add(ev);
    }

    if (batch.isEmpty()) {
      return CompletableFuture.completedFuture(null);
    }

    return storageExecutor
        .<Void>submit(
            () -> {
              repository.insertAuditEvents(batch);
              return null;
            })
        .exceptionally(
            ex -> {
              warnWriteFailureRateLimited(ex.getMessage());
              return null;
            });
  }

  /**
   * Performs a synchronous best-effort flush of all remaining queued events during shutdown.
   *
   * @param timeoutMillis maximum wait duration
   */
  public void flushRemaining(long timeoutMillis) {
    if (!enabled) {
      return;
    }
    List<AuditEvent> remaining = new ArrayList<>();
    AuditEvent ev;
    while ((ev = queue.poll()) != null) {
      queueSize.decrementAndGet();
      remaining.add(ev);
    }
    if (remaining.isEmpty()) {
      return;
    }

    try {
      storageExecutor
          .submit(
              () -> {
                repository.insertAuditEvents(remaining);
                return null;
              })
          .get(Math.max(100, timeoutMillis), TimeUnit.MILLISECONDS);
    } catch (Throwable t) {
      logger.log(Level.WARNING, "Shutdown audit log flush incomplete: " + t.getMessage());
    }
  }

  /**
   * Queries historical audit records for the given username.
   *
   * @param nameLower normalized username
   * @param limit maximum records to return (capped at 20)
   * @return future containing list of audit events
   */
  public CompletableFuture<List<AuditEvent>> queryLogs(String nameLower, int limit) {
    if (!enabled) {
      return CompletableFuture.completedFuture(Collections.emptyList());
    }
    return storageExecutor
        .submit(() -> repository.findAuditLogsByName(nameLower, limit))
        .exceptionally(ex -> Collections.emptyList());
  }

  /**
   * Purges audit records older than the specified retention window in days.
   *
   * @param retentionDays retention limit in days
   * @return future completing with the count of deleted rows
   */
  public CompletableFuture<Integer> purgeOldLogs(int retentionDays) {
    if (!enabled || retentionDays <= 0) {
      return CompletableFuture.completedFuture(0);
    }
    long cutoffMillis = clock.millis() - TimeUnit.DAYS.toMillis(retentionDays);
    return storageExecutor
        .submit(() -> repository.purgeAuditLogsOlderThan(cutoffMillis))
        .exceptionally(ex -> 0);
  }
}
