package com.syauth.core.storage;

import com.syauth.core.auth.SessionRepository;
import java.util.Objects;

/**
 * Owns the selected database backend for the process: the account repository, the session
 * repository, and the underlying pool/file handle.
 *
 * <p>Closing the handle closes the backend once; subsequent calls are no-ops. The storage executor
 * also closes the account repository (SQLite path), which is safe because all closes are
 * idempotent.
 */
public final class StorageHandle implements AutoCloseable {

  private final DatabaseType type;
  private final AccountRepository accountRepository;
  private final SessionRepository sessionRepository;
  private final ConnectionSource connectionSource;
  private final AutoCloseable resource;
  private volatile boolean closed;

  public StorageHandle(
      DatabaseType type,
      AccountRepository accountRepository,
      SessionRepository sessionRepository,
      ConnectionSource connectionSource,
      AutoCloseable resource) {
    this.type = Objects.requireNonNull(type, "type cannot be null");
    this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository");
    this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository");
    this.connectionSource = Objects.requireNonNull(connectionSource, "connectionSource");
    this.resource = resource;
  }

  /** Returns the connection source for raw maintenance operations (e.g. migration tooling). */
  public ConnectionSource connectionSource() {
    return connectionSource;
  }

  public DatabaseType type() {
    return type;
  }

  public AccountRepository accountRepository() {
    return accountRepository;
  }

  public SessionRepository sessionRepository() {
    return sessionRepository;
  }

  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    try {
      accountRepository.close();
    } catch (Exception ignored) {
      // best-effort close; the pool/file is closed below as well
    }
    try {
      sessionRepository.close();
    } catch (Exception ignored) {
      // best-effort close
    }
    if (resource != null) {
      try {
        resource.close();
      } catch (Exception ignored) {
        // best-effort close
      }
    }
  }
}
