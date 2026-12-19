package com.syauth.core.storage;

import java.util.Locale;
import java.util.Objects;

/**
 * MySQL/MariaDB connection settings.
 *
 * <p>The password is only ever used to open the connection pool. It must never be logged; {@link
 * #toString()} intentionally redacts it.
 *
 * @param host database host
 * @param port database port
 * @param database schema name
 * @param username database user
 * @param password database password (may be empty)
 * @param parameters extra JDBC URL parameters (without the leading {@code ?})
 * @param pool connection pool settings
 */
public record MysqlSettings(
    String host,
    int port,
    String database,
    String username,
    String password,
    String parameters,
    PoolSettings pool) {

  private static final String FORCED_ENCODING = "characterEncoding=UTF-8";

  public MysqlSettings {
    Objects.requireNonNull(host, "host cannot be null");
    Objects.requireNonNull(database, "database cannot be null");
    Objects.requireNonNull(username, "username cannot be null");
    Objects.requireNonNull(password, "password cannot be null");
    Objects.requireNonNull(pool, "pool cannot be null");
    if (host.isBlank()) {
      throw new IllegalArgumentException("host must not be blank");
    }
    if (port < 1 || port > 65_535) {
      throw new IllegalArgumentException("port must be between 1 and 65535");
    }
    if (database.isBlank() || database.contains("/")) {
      throw new IllegalArgumentException("database name must be non-blank and contain no '/'");
    }
    if (username.isBlank()) {
      throw new IllegalArgumentException("username must not be blank");
    }
    parameters = parameters == null ? "" : parameters.trim();
  }

  /**
   * Builds the JDBC URL, ensuring UTF-8 character encoding is requested.
   *
   * @return JDBC URL for the MySQL connector
   */
  public String jdbcUrl() {
    StringBuilder url =
        new StringBuilder("jdbc:mysql://")
            .append(host)
            .append(':')
            .append(port)
            .append('/')
            .append(database);

    StringBuilder query = new StringBuilder();
    if (!parameters.isEmpty()) {
      query.append(parameters);
    }
    String lower = query.toString().toLowerCase(Locale.ROOT);
    if (!lower.contains("characterencoding=")) {
      if (query.length() > 0 && !query.toString().endsWith("&")) {
        query.append('&');
      }
      query.append(FORCED_ENCODING);
    }
    if (!lower.contains("useunicode=")) {
      if (query.length() > 0 && !query.toString().endsWith("&")) {
        query.append('&');
      }
      query.append("useUnicode=true");
    }
    if (query.length() > 0) {
      url.append('?').append(query);
    }
    return url.toString();
  }

  /** Redacts the password so settings can safely appear in diagnostics. */
  @Override
  public String toString() {
    return "MysqlSettings[host="
        + host
        + ", port="
        + port
        + ", database="
        + database
        + ", username="
        + username
        + ", password=***, pool="
        + pool
        + "]";
  }
}
