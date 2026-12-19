package com.syauth.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VelocityConfigLoaderTest {

  @Test
  void writesAndLoadsDefaultConfiguration(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("config.yml");
    VelocityConfig config = VelocityConfigLoader.load(file, dir);

    assertTrue(Files.exists(file));
    assertTrue(config.enabled());
    assertEquals("auth", config.authenticationServer());
    assertEquals(List.of("auth"), config.allowedServersBeforeAuthentication());
    assertTrue(config.blockUnauthenticatedServerSwitch());
    assertTrue(config.disconnectOnProxyAuthFailure());
    assertFalse(config.messagingEnabled());
    assertTrue(config.usesMysql() == false);
    assertEquals(5, config.revalidationSeconds());
  }

  @Test
  void loadsMysqlAndMessagingSettings(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("config.yml");
    Files.writeString(
        file,
        """
        enabled: true
        authentication-server: login
        allowed-servers-before-authentication:
          - login
          - lobby
        authenticated-server-access:
          - lobby
          - survival
        block-unauthenticated-server-switch: true
        disconnect-on-proxy-auth-failure: false
        revalidation-seconds: 10
        network:
          shared-secret: "0123456789abcdef-unit-secret"
        storage:
          type: mysql
          mysql:
            host: db.internal
            port: 3307
            database: syauth
            username: syauth
            password: secret
            parameters: "useSSL=false"
            pool:
              maximum-pool-size: 6
              minimum-idle: 1
        """);
    VelocityConfig config = VelocityConfigLoader.load(file, dir);
    assertEquals("login", config.authenticationServer());
    assertEquals(List.of("login", "lobby"), config.allowedServersBeforeAuthentication());
    assertEquals(List.of("lobby", "survival"), config.authenticatedServerAccess());
    assertFalse(config.disconnectOnProxyAuthFailure());
    assertEquals(10, config.revalidationSeconds());
    assertTrue(config.messagingEnabled());
    assertTrue(config.usesMysql());
    assertEquals("db.internal", config.database().requireMysql().host());
    assertEquals(6, config.database().requireMysql().pool().maximumPoolSize());
    // Credentials never appear in diagnostics.
    assertFalse(config.database().requireMysql().toString().contains("secret"));
  }

  @Test
  void rejectsShortSharedSecret(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("short.yml");
    Files.writeString(
        file,
        """
        enabled: true
        authentication-server: auth
        network:
          shared-secret: "too-short"
        """);
    VelocityConfigLoader.InvalidConfigException ex =
        assertThrows(
            VelocityConfigLoader.InvalidConfigException.class,
            () -> VelocityConfigLoader.load(file, dir));
    assertTrue(ex.getMessage().contains("shared-secret"));
  }

  @Test
  void rejectsUnknownStorageTypeAndBadPool(@TempDir Path dir) throws Exception {
    Path unknown = dir.resolve("unknown.yml");
    Files.writeString(unknown, "enabled: true\nstorage:\n  type: oracle\n");
    assertThrows(
        VelocityConfigLoader.InvalidConfigException.class,
        () -> VelocityConfigLoader.load(unknown, dir));

    Path badPool = dir.resolve("badpool.yml");
    Files.writeString(
        badPool,
        """
        enabled: true
        storage:
          type: mysql
          mysql:
            host: localhost
            port: 3306
            database: syauth
            username: syauth
            password: ""
            pool:
              maximum-pool-size: 0
        """);
    assertThrows(
        VelocityConfigLoader.InvalidConfigException.class,
        () -> VelocityConfigLoader.load(badPool, dir));
  }

  @Test
  void rejectsInvalidRevalidationInterval(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("interval.yml");
    Files.writeString(file, "enabled: true\nrevalidation-seconds: 99999\n");
    assertThrows(
        VelocityConfigLoader.InvalidConfigException.class,
        () -> VelocityConfigLoader.load(file, dir));
  }
}
