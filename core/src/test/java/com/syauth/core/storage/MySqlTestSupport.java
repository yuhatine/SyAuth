package com.syauth.core.storage;

import java.util.Optional;

/**
 * Locates a MySQL/MariaDB test database for integration tests.
 *
 * <p>Configuration (environment variable first, system property second): {@code
 * SYAUTH_TEST_MYSQL_HOST}, {@code SYAUTH_TEST_MYSQL_PORT} (default 3306), {@code
 * SYAUTH_TEST_MYSQL_DATABASE}, {@code SYAUTH_TEST_MYSQL_USER}, {@code SYAUTH_TEST_MYSQL_PASSWORD}.
 *
 * <p>When no host is configured the integration tests are skipped through JUnit assumptions; they
 * are never silently faked.
 */
public final class MySqlTestSupport {

  private MySqlTestSupport() {}

  /**
   * Returns the test settings, or empty when no test database is configured.
   *
   * @return settings or empty
   */
  public static Optional<MysqlSettings> settings() {
    String host = resolve("SYAUTH_TEST_MYSQL_HOST", "syauth.test.mysql.host");
    if (host == null || host.isBlank()) {
      return Optional.empty();
    }
    String port = resolve("SYAUTH_TEST_MYSQL_PORT", "syauth.test.mysql.port");
    String database = resolve("SYAUTH_TEST_MYSQL_DATABASE", "syauth.test.mysql.database");
    String user = resolve("SYAUTH_TEST_MYSQL_USER", "syauth.test.mysql.user");
    String password = resolve("SYAUTH_TEST_MYSQL_PASSWORD", "syauth.test.mysql.password");
    String parameters = resolve("SYAUTH_TEST_MYSQL_PARAMETERS", "syauth.test.mysql.parameters");
    return Optional.of(
        new MysqlSettings(
            host.trim(),
            port == null || port.isBlank() ? 3306 : Integer.parseInt(port.trim()),
            database == null || database.isBlank() ? "syauth_test" : database.trim(),
            user == null || user.isBlank() ? "syauth" : user.trim(),
            password == null ? "" : password,
            parameters == null || parameters.isBlank()
                ? "useSSL=false&serverTimezone=UTC"
                : parameters.trim(),
            new PoolSettings(4, 1, 5_000L, 600_000L, 1_800_000L)));
  }

  private static String resolve(String env, String prop) {
    String value = System.getenv(env);
    if (value != null && !value.isBlank()) {
      return value;
    }
    value = System.getProperty(prop);
    return value == null || value.isBlank() ? null : value;
  }
}
