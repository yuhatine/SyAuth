package com.syauth.core.storage;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Platform-neutral storage configuration resolved from a plugin configuration file.
 *
 * @param type selected database backend
 * @param sqliteFile SQLite database file path
 * @param mysql MySQL settings, or null when SQLite is selected
 */
public record DatabaseConfig(DatabaseType type, Path sqliteFile, MysqlSettings mysql) {

  public DatabaseConfig {
    Objects.requireNonNull(type, "type cannot be null");
  }

  /**
   * Creates an SQLite configuration.
   *
   * @param sqliteFile database file
   * @return configuration
   */
  public static DatabaseConfig sqlite(Path sqliteFile) {
    return new DatabaseConfig(
        DatabaseType.SQLITE, Objects.requireNonNull(sqliteFile, "sqliteFile cannot be null"), null);
  }

  /**
   * Creates a MySQL configuration.
   *
   * @param settings MySQL settings
   * @return configuration
   */
  public static DatabaseConfig mysql(MysqlSettings settings) {
    return new DatabaseConfig(
        DatabaseType.MYSQL, null, Objects.requireNonNull(settings, "settings cannot be null"));
  }

  /**
   * Returns the MySQL settings, failing loudly when the configuration is SQLite.
   *
   * @return MySQL settings
   */
  public MysqlSettings requireMysql() {
    if (mysql == null) {
      throw new IllegalStateException("MySQL settings are not configured");
    }
    return mysql;
  }
}
