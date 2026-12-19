package com.syauth.core.storage;

/** Supported database backends. */
public enum DatabaseType {

  /** Embedded SQLite file, provided by the server runtime. */
  SQLITE,

  /** MySQL 8+ or compatible MariaDB, pooled through HikariCP. */
  MYSQL;

  /**
   * Parses a configured type value.
   *
   * @param value raw configuration value
   * @return parsed type
   * @throws IllegalArgumentException if the value is not a known type
   */
  public static DatabaseType parse(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("database type must not be blank");
    }
    return DatabaseType.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
  }
}
