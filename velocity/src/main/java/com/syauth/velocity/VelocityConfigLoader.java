package com.syauth.velocity;

import com.syauth.core.storage.DatabaseConfig;
import com.syauth.core.storage.MysqlSettings;
import com.syauth.core.storage.PoolSettings;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Loads and validates the Velocity plugin configuration (snakeyaml, shaded and relocated). */
public final class VelocityConfigLoader {

  private static final int MIN_SHARED_SECRET_LENGTH = 16;
  private static final int DEFAULT_MAX_POOL = 10;

  private VelocityConfigLoader() {}

  /** Thrown when the configuration file cannot be used. */
  public static final class InvalidConfigException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public InvalidConfigException(String message) {
      super(message);
    }

    public InvalidConfigException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  /**
   * Loads the configuration, creating a default file when missing.
   *
   * @param configFile configuration file path
   * @param dataDirectory plugin data directory (SQLite fallback path)
   * @return loaded configuration
   */
  public static VelocityConfig load(Path configFile, Path dataDirectory) {
    if (!Files.exists(configFile)) {
      try {
        Files.createDirectories(configFile.getParent());
        Files.writeString(configFile, defaultConfigYaml(), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new InvalidConfigException("cannot create default config at " + configFile, e);
      }
    }

    Map<String, Object> root;
    try (InputStream in = Files.newInputStream(configFile)) {
      Object loaded = new org.yaml.snakeyaml.Yaml().load(in);
      if (!(loaded instanceof Map)) {
        throw new InvalidConfigException("configuration file is empty or not a YAML mapping");
      }
      @SuppressWarnings("unchecked")
      Map<String, Object> cast = (Map<String, Object>) loaded;
      root = cast;
    } catch (IOException e) {
      throw new InvalidConfigException("cannot read configuration file at " + configFile, e);
    }

    boolean enabled = bool(root, "enabled", true);
    String authenticationServer = str(root, "authentication-server", "auth");
    List<String> allowedBefore = stringList(root, "allowed-servers-before-authentication");
    List<String> authenticatedAccess = stringList(root, "authenticated-server-access");
    boolean blockUnauthenticated = bool(root, "block-unauthenticated-server-switch", true);
    boolean disconnectOnFailure = bool(root, "disconnect-on-proxy-auth-failure", true);
    String sharedSecret = str(root, "network.shared-secret", "");
    int revalidationSeconds = (int) longOf(root, "revalidation-seconds", 5L);

    if (allowedBefore.isEmpty()) {
      allowedBefore = List.of(authenticationServer);
    }
    if (revalidationSeconds < 0 || revalidationSeconds > 3600) {
      throw new InvalidConfigException("revalidation-seconds must be between 0 and 3600");
    }
    if (!sharedSecret.isEmpty() && sharedSecret.length() < MIN_SHARED_SECRET_LENGTH) {
      throw new InvalidConfigException(
          "network.shared-secret must be at least " + MIN_SHARED_SECRET_LENGTH + " characters");
    }

    DatabaseConfig database = loadDatabase(root, dataDirectory);

    return new VelocityConfig(
        enabled,
        authenticationServer,
        allowedBefore,
        authenticatedAccess,
        blockUnauthenticated,
        disconnectOnFailure,
        sharedSecret,
        database,
        revalidationSeconds);
  }

  private static DatabaseConfig loadDatabase(Map<String, Object> root, Path dataDirectory) {
    String type = str(root, "storage.type", "sqlite").toLowerCase(Locale.ROOT);
    if (!"sqlite".equals(type) && !"mysql".equals(type)) {
      throw new InvalidConfigException("storage.type must be 'sqlite' or 'mysql'");
    }
    String sqliteFile = str(root, "storage.sqlite-file", "sessions.db");
    if ("sqlite".equals(type)) {
      return DatabaseConfig.sqlite(dataDirectory.resolve(sqliteFile));
    }

    String host = str(root, "storage.mysql.host", "localhost");
    long port = longOf(root, "storage.mysql.port", 3306L);
    String database = str(root, "storage.mysql.database", "syauth");
    String username = str(root, "storage.mysql.username", "syauth");
    String password = str(root, "storage.mysql.password", "");
    String parameters = str(root, "storage.mysql.parameters", "useSSL=false&serverTimezone=UTC");
    int maxPool = (int) longOf(root, "storage.mysql.pool.maximum-pool-size", DEFAULT_MAX_POOL);
    int minIdle = (int) longOf(root, "storage.mysql.pool.minimum-idle", 2L);
    long connectionTimeout = longOf(root, "storage.mysql.pool.connection-timeout", 5_000L);
    long idleTimeout = longOf(root, "storage.mysql.pool.idle-timeout", 600_000L);
    long maxLifetime = longOf(root, "storage.mysql.pool.max-lifetime", 1_800_000L);
    try {
      return DatabaseConfig.mysql(
          new MysqlSettings(
              host,
              (int) port,
              database,
              username,
              password,
              parameters,
              new PoolSettings(maxPool, minIdle, connectionTimeout, idleTimeout, maxLifetime)));
    } catch (IllegalArgumentException e) {
      throw new InvalidConfigException(e.getMessage(), e);
    }
  }

  private static Object lookup(Map<String, Object> root, String dottedKey) {
    String[] parts = dottedKey.split("\\.");
    Object current = root;
    for (String part : parts) {
      if (!(current instanceof Map<?, ?> map)) {
        return null;
      }
      current = map.get(part);
    }
    return current;
  }

  private static boolean bool(Map<String, Object> root, String key, boolean fallback) {
    Object value = lookup(root, key);
    if (value instanceof Boolean b) {
      return b;
    }
    return fallback;
  }

  private static String str(Map<String, Object> root, String key, String fallback) {
    Object value = lookup(root, key);
    if (value instanceof String s) {
      return s;
    }
    return fallback;
  }

  private static long longOf(Map<String, Object> root, String key, long fallback) {
    Object value = lookup(root, key);
    if (value instanceof Number n) {
      return n.longValue();
    }
    if (value instanceof String s) {
      try {
        return Long.parseLong(s.trim());
      } catch (NumberFormatException e) {
        throw new InvalidConfigException(key + " must be a number");
      }
    }
    return fallback;
  }

  private static List<String> stringList(Map<String, Object> root, String key) {
    Object value = lookup(root, key);
    if (value instanceof List<?> list) {
      List<String> result = new ArrayList<>();
      for (Object item : list) {
        if (item instanceof String s && !s.isBlank()) {
          result.add(s.trim());
        }
      }
      return Collections.unmodifiableList(result);
    }
    return List.of();
  }

  /** Returns the default configuration text written for first start. */
  public static String defaultConfigYaml() {
    return """
        # SyAuth Velocity configuration
        enabled: true

        # Backend players are routed here before authentication.
        authentication-server: auth

        # Servers reachable before authentication (defaults to the authentication server).
        allowed-servers-before-authentication:
          - auth

        # Servers authenticated players may join. Empty list = all servers.
        authenticated-server-access: []

        # Enforce the gate on every server switch, not only the initial connect.
        block-unauthenticated-server-switch: true

        # Disconnect players when session validation itself fails (database unavailable).
        disconnect-on-proxy-auth-failure: true

        # Background session revalidation interval in seconds (0 disables periodic checks).
        revalidation-seconds: 5

        # Shared secret with the Paper backends for signed plugin messages (empty disables
        # messages; session state then relies on the shared database). Must be identical on
        # every backend and at least 16 characters. Never commit it.
        network:
          shared-secret: ""

        # Shared database configuration. Must match the Paper backends.
        storage:
          type: sqlite
          sqlite-file: sessions.db
          # Used when type is mysql:
          mysql:
            host: localhost
            port: 3306
            database: syauth
            username: syauth
            password: ""
            parameters: "useSSL=false&serverTimezone=UTC"
            pool:
              maximum-pool-size: 10
              minimum-idle: 2
              connection-timeout: 5000
              idle-timeout: 600000
              max-lifetime: 1800000
        """;
  }
}
