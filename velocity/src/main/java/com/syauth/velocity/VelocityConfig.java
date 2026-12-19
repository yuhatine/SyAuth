package com.syauth.velocity;

import com.syauth.core.storage.DatabaseConfig;
import com.syauth.core.storage.DatabaseType;
import com.syauth.core.storage.MysqlSettings;
import com.syauth.core.storage.PoolSettings;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Immutable Velocity-side configuration.
 *
 * @param enabled master switch for the authentication gate
 * @param authenticationServer backend players are routed to before authentication
 * @param allowedServersBeforeAuthentication servers reachable before authentication
 * @param authenticatedServerAccess servers authenticated players may join (empty = all)
 * @param blockUnauthenticatedServerSwitch enforce the gate on every server switch
 * @param disconnectOnProxyAuthFailure disconnect players when session validation itself fails
 * @param sharedSecret HMAC secret shared with the Paper backends (empty disables messages)
 * @param database shared database configuration
 * @param revalidationSeconds interval between background session revalidations (0 disables)
 */
public record VelocityConfig(
    boolean enabled,
    String authenticationServer,
    List<String> allowedServersBeforeAuthentication,
    List<String> authenticatedServerAccess,
    boolean blockUnauthenticatedServerSwitch,
    boolean disconnectOnProxyAuthFailure,
    String sharedSecret,
    DatabaseConfig database,
    int revalidationSeconds) {

  public VelocityConfig {
    Objects.requireNonNull(allowedServersBeforeAuthentication, "allowed servers cannot be null");
    Objects.requireNonNull(authenticatedServerAccess, "authenticated access cannot be null");
    Objects.requireNonNull(sharedSecret, "sharedSecret cannot be null");
    Objects.requireNonNull(database, "database cannot be null");
    authenticationServer = authenticationServer == null ? "" : authenticationServer;
    allowedServersBeforeAuthentication = List.copyOf(allowedServersBeforeAuthentication);
    authenticatedServerAccess = List.copyOf(authenticatedServerAccess);
  }

  /** Returns whether signed proxy messages are configured. */
  public boolean messagingEnabled() {
    return !sharedSecret.isEmpty();
  }

  /** Returns whether an authentication server is configured. */
  public boolean hasAuthenticationServer() {
    return !authenticationServer.isBlank();
  }

  /**
   * Builds the documented default configuration.
   *
   * @param dataDirectory plugin data directory (used for the SQLite fallback path)
   * @return default configuration
   */
  public static VelocityConfig defaults(Path dataDirectory) {
    return new VelocityConfig(
        true,
        "auth",
        List.of("auth"),
        List.of(),
        true,
        true,
        "",
        DatabaseConfig.sqlite(dataDirectory.resolve("sessions.db")),
        5);
  }

  /**
   * Builds a MySQL-backed database configuration.
   *
   * @param host database host
   * @param port database port
   * @param database database name
   * @param username database user
   * @param password database password
   * @param parameters extra JDBC parameters
   * @param maxPoolSize connection pool size
   * @return database configuration
   */
  public static DatabaseConfig mysqlDatabase(
      String host,
      int port,
      String database,
      String username,
      String password,
      String parameters,
      int maxPoolSize) {
    return DatabaseConfig.mysql(
        new MysqlSettings(
            host,
            port,
            database,
            username,
            password,
            parameters,
            new PoolSettings(maxPoolSize, 1, 5_000L, 600_000L, 1_800_000L)));
  }

  /** Returns whether the configuration selects MySQL. */
  public boolean usesMysql() {
    return database.type() == DatabaseType.MYSQL;
  }
}
