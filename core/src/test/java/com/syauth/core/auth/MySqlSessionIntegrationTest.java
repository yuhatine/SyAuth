package com.syauth.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.storage.DatabaseConfig;
import com.syauth.core.storage.DatabaseFactory;
import com.syauth.core.storage.MySqlTestSupport;
import com.syauth.core.storage.MysqlSettings;
import com.syauth.core.storage.StorageExecutor;
import com.syauth.core.storage.StorageHandle;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Cross-server session synchronization against a real MySQL/MariaDB database: two independent
 * storage handles (simulating two backend servers) share session state through the database.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MySqlSessionIntegrationTest {

  private StorageHandle handleA;
  private StorageHandle handleB;
  private StorageExecutor executorA;
  private StorageExecutor executorB;
  private SessionService serviceA;
  private SessionService serviceB;

  @BeforeEach
  void setUp() {
    MysqlSettings settings = MySqlTestSupport.settings().orElse(null);
    Assumptions.assumeTrue(settings != null, "MySQL test database not configured; skipping");
    DatabaseConfig config = DatabaseConfig.mysql(settings);
    handleA = DatabaseFactory.open(config, Logger.getLogger("test"));
    handleB = DatabaseFactory.open(config, Logger.getLogger("test"));
    try (Connection conn = handleA.connectionSource().getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.executeUpdate("DELETE FROM syauth_sessions;");
    } catch (Exception e) {
      throw new AssertionError(e);
    }
    executorA = new StorageExecutor(handleA.sessionRepository());
    executorB = new StorageExecutor(handleB.sessionRepository());
    Clock clock = Clock.systemUTC();
    serviceA =
        new SessionService(
            handleA.sessionRepository(), executorA, clock, Logger.getAnonymousLogger());
    serviceB =
        new SessionService(
            handleB.sessionRepository(), executorB, clock, Logger.getAnonymousLogger());
  }

  @AfterEach
  void tearDown() {
    if (executorA != null) {
      executorA.close();
    }
    if (executorB != null) {
      executorB.close();
    }
    if (handleA != null) {
      handleA.close();
    }
    if (handleB != null) {
      handleB.close();
    }
  }

  @Test
  void sessionCreatedOnServerAIsValidOnServerB() throws Exception {
    UUID player = UUID.randomUUID();
    SessionService.Issued issued =
        serviceA.create(5L, player, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);

    Optional<SessionRecord> onB = serviceB.findValid(player).get(5, TimeUnit.SECONDS);
    assertTrue(onB.isPresent());
    assertEquals(5L, onB.get().accountId());
    assertEquals(issued.session().expiresAt(), onB.get().expiresAt());
  }

  @Test
  void revocationOnServerBInvalidatesSessionOnServerA() throws Exception {
    UUID player = UUID.randomUUID();
    serviceA.create(5L, player, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    assertTrue(serviceB.revoke(player).get(5, TimeUnit.SECONDS));
    assertTrue(serviceA.findValid(player).get(5, TimeUnit.SECONDS).isEmpty());
  }

  @Test
  void passwordChangeRevocationOnServerAPropagatesToServerB() throws Exception {
    UUID player = UUID.randomUUID();
    serviceB.create(12L, player, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    assertEquals(1, serviceA.revokeAllForAccount(12L).get(5, TimeUnit.SECONDS));
    assertTrue(serviceB.findValid(player).get(5, TimeUnit.SECONDS).isEmpty());
  }

  @Test
  void concurrentLoginOnTwoServersLeavesOneUsableSession() throws Exception {
    UUID player = UUID.randomUUID();
    serviceA.create(5L, player, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    serviceB.create(5L, player, Duration.ofMinutes(45)).get(5, TimeUnit.SECONDS);
    Optional<SessionRecord> valid = serviceA.findValid(player).get(5, TimeUnit.SECONDS);
    assertTrue(valid.isPresent());
    // The later login (server B) owns the row: 45 minutes TTL.
    long expected = valid.get().createdAt() + Duration.ofMinutes(45).toMillis();
    assertEquals(expected, valid.get().expiresAt());
  }
}
