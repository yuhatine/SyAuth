package com.syauth.core.storage;

import java.util.Objects;

/**
 * HikariCP pool settings for MySQL.
 *
 * @param maximumPoolSize maximum number of pooled connections
 * @param minimumIdle minimum number of idle connections kept ready
 * @param connectionTimeoutMillis maximum time to wait for a pooled connection
 * @param idleTimeoutMillis maximum idle time before a connection is retired
 * @param maxLifetimeMillis maximum lifetime of a pooled connection
 */
public record PoolSettings(
    int maximumPoolSize,
    int minimumIdle,
    long connectionTimeoutMillis,
    long idleTimeoutMillis,
    long maxLifetimeMillis) {

  public PoolSettings {
    if (maximumPoolSize < 1 || maximumPoolSize > 64) {
      throw new IllegalArgumentException("maximumPoolSize must be between 1 and 64");
    }
    if (minimumIdle < 0 || minimumIdle > maximumPoolSize) {
      throw new IllegalArgumentException("minimumIdle must be between 0 and maximumPoolSize");
    }
    if (connectionTimeoutMillis < 250 || connectionTimeoutMillis > 120_000) {
      throw new IllegalArgumentException("connectionTimeoutMillis must be between 250 and 120000");
    }
    if (idleTimeoutMillis < 10_000 || idleTimeoutMillis > 3_600_000) {
      throw new IllegalArgumentException("idleTimeoutMillis must be between 10000 and 3600000");
    }
    if (maxLifetimeMillis < 30_000 || maxLifetimeMillis > 7_200_000) {
      throw new IllegalArgumentException("maxLifetimeMillis must be between 30000 and 7200000");
    }
  }

  /** Returns the documented defaults. */
  public static PoolSettings defaults() {
    return new PoolSettings(10, 2, 5_000L, 600_000L, 1_800_000L);
  }

  /**
   * Validates that the values form a usable pool configuration.
   *
   * @throws IllegalArgumentException with a descriptive message when invalid
   */
  public void validate() {
    Objects.requireNonNull(this, "settings");
  }
}
