package com.syauth.core.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Creates the configured database backend: SQLite file or a pooled MySQL/MariaDB connection.
 *
 * <p>Connection failures are surfaced as {@link StorageException} so the platform layer can enter
 * its fail-closed guard instead of running with broken storage. Database passwords are never
 * logged.
 */
public final class DatabaseFactory {

  private DatabaseFactory() {}

  /**
   * Opens the storage described by the configuration.
   *
   * @param config storage configuration
   * @param logger logger for non-sensitive diagnostics
   * @return handle owning repositories and the backend resource
   * @throws StorageException when the backend cannot be opened
   */
  public static StorageHandle open(DatabaseConfig config, Logger logger) {
    Objects.requireNonNull(config, "config cannot be null");
    Objects.requireNonNull(logger, "logger cannot be null");
    return config.type() == DatabaseType.MYSQL
        ? openMysql(config.requireMysql())
        : openSqlite(config.sqliteFile());
  }

  private static StorageHandle openSqlite(Path sqliteFile) {
    if (sqliteFile == null) {
      throw new StorageException("SQLite database file is not configured");
    }
    try {
      AccountRepository accounts = new SqliteAccountRepository(sqliteFile);
      ConnectionSource source =
          () -> {
            Connection conn =
                DriverManager.getConnection("jdbc:sqlite:" + sqliteFile.toAbsolutePath());
            try (Statement stmt = conn.createStatement()) {
              stmt.execute("PRAGMA busy_timeout = 5000;");
            } catch (SQLException ignored) {
              // busy timeout is a performance hint; connection remains usable without it
            }
            return conn;
          };
      JdbcSessionRepository sessions = new JdbcSessionRepository(source, DatabaseType.SQLITE);
      return new StorageHandle(DatabaseType.SQLITE, accounts, sessions, source, accounts);
    } catch (StorageException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new StorageException("Failed to open SQLite database at " + sqliteFile, e);
    }
  }

  private static StorageHandle openMysql(MysqlSettings settings) {
    HikariDataSource dataSource;
    try {
      HikariConfig hikari = new HikariConfig();
      hikari.setPoolName("syauth");
      hikari.setJdbcUrl(settings.jdbcUrl());
      hikari.setUsername(settings.username());
      hikari.setPassword(settings.password());
      hikari.setDriverClassName(resolveDriverClassName());
      hikari.setMaximumPoolSize(settings.pool().maximumPoolSize());
      hikari.setMinimumIdle(settings.pool().minimumIdle());
      hikari.setConnectionTimeout(settings.pool().connectionTimeoutMillis());
      hikari.setIdleTimeout(settings.pool().idleTimeoutMillis());
      hikari.setMaxLifetime(settings.pool().maxLifetimeMillis());
      hikari.setAutoCommit(true);
      hikari.setConnectionInitSql("SET NAMES utf8mb4;");
      dataSource = new HikariDataSource(hikari);
    } catch (RuntimeException e) {
      throw new StorageException(
          "Failed to initialize MySQL connection pool for "
              + settings.host()
              + ':'
              + settings.port()
              + '/'
              + settings.database(),
          e);
    }

    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.execute("SELECT 1;");
    } catch (SQLException e) {
      try {
        dataSource.close();
      } catch (Exception ignored) {
        // best-effort cleanup
      }
      throw new StorageException(
          "MySQL connection failed for "
              + settings.host()
              + ':'
              + settings.port()
              + '/'
              + settings.database()
              + " ("
              + e.getClass().getSimpleName()
              + ")",
          e);
    }

    try {
      ConnectionSource source = dataSource::getConnection;
      AccountRepository accounts = new MySQLAccountRepository(source, dataSource);
      JdbcSessionRepository sessions = new JdbcSessionRepository(source, DatabaseType.MYSQL);
      return new StorageHandle(DatabaseType.MYSQL, accounts, sessions, source, dataSource);
    } catch (RuntimeException e) {
      try {
        dataSource.close();
      } catch (Exception ignored) {
        // best-effort cleanup
      }
      if (e instanceof StorageException se) {
        throw se;
      }
      throw new StorageException("Failed to initialize MySQL repositories", e);
    }
  }

  /**
   * Resolves the MySQL driver class name, tolerating relocation of the shaded driver.
   *
   * @return class name present on the classpath
   * @throws StorageException when no driver can be found
   */
  static String resolveDriverClassName() {
    String[] candidates =
        new String[] {"com.mysql.cj.jdbc.Driver", "com.syauth.libs.mysql.cj.jdbc.Driver"};
    for (String candidate : candidates) {
      try {
        Class.forName(candidate, false, DatabaseFactory.class.getClassLoader());
        return candidate;
      } catch (ClassNotFoundException | LinkageError ignored) {
        // try the next candidate
      }
    }
    throw new StorageException("MySQL JDBC driver is not present on the classpath");
  }
}
