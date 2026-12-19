package com.syauth.core.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.account.Account;
import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.NewAccount;
import com.syauth.core.audit.AuditEvent;
import com.syauth.core.audit.AuditType;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration tests against a real MySQL/MariaDB server.
 *
 * <p>Runs only when {@code SYAUTH_TEST_MYSQL_HOST} (or the matching system property) is configured;
 * otherwise every test is skipped. Verified locally against MariaDB 10.11; the same driver path
 * serves MySQL 8+.
 */
class MySqlStorageIntegrationTest {

  private StorageHandle handle;
  private AccountRepository repository;

  @BeforeEach
  void setUp() {
    MysqlSettings settings = MySqlTestSupport.settings().orElse(null);
    Assumptions.assumeTrue(settings != null, "MySQL test database not configured; skipping");
    handle =
        DatabaseFactory.open(
            DatabaseConfig.mysql(settings), java.util.logging.Logger.getLogger("test"));
    repository = handle.accountRepository();
    cleanup();
  }

  @AfterEach
  void tearDown() {
    if (handle != null) {
      handle.close();
      handle = null;
    }
  }

  private void cleanup() {
    try (Connection conn = handle.connectionSource().getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.executeUpdate("DELETE FROM syauth_sessions;");
      stmt.executeUpdate("DELETE FROM audit_log;");
      stmt.executeUpdate("DELETE FROM accounts;");
    } catch (Exception e) {
      throw new AssertionError("cleanup failed", e);
    }
  }

  @Test
  void opensSchemaAndRecordsVersion() {
    assertEquals(DatabaseType.MYSQL, handle.type());
    try (Connection conn = handle.connectionSource().getConnection();
        Statement stmt = conn.createStatement()) {
      try (ResultSet rs =
          stmt.executeQuery("SELECT meta_value FROM syauth_meta WHERE meta_key='schema_version'")) {
        assertTrue(rs.next());
        assertEquals(
            String.valueOf(MySQLAccountRepository.CURRENT_SCHEMA_VERSION), rs.getString(1));
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE()"
                  + " AND table_name='accounts' AND index_name='uq_accounts_uuid'")) {
        assertTrue(rs.next());
        assertEquals(1, rs.getInt(1), "unique uuid index must exist");
      }
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void accountRoundTrip() {
    NewAccount bedrock =
        new NewAccount(
            ".steve",
            ".Steve",
            "$argon2id$hash",
            1000L,
            "1.2.3.4",
            "uuid-1",
            AccountPlatform.BEDROCK);
    assertTrue(repository.insert(bedrock));

    Account byName = repository.findByNameLower(".steve").orElseThrow();
    assertEquals("uuid-1", byName.uuid());
    assertEquals(AccountPlatform.BEDROCK, byName.platform());

    Account byUuid = repository.findByUuid("uuid-1").orElseThrow();
    assertEquals(".steve", byName.nameLower());
    assertTrue(repository.updatePasswordHash(".steve", "$argon2id$newhash"));
    repository.recordLogin(".steve", 2000L, "5.6.7.8");
    Account updated = repository.findByNameLower(".steve").orElseThrow();
    assertEquals("$argon2id$newhash", updated.passwordHash());
    assertEquals(2000L, updated.lastLoginAt());
    assertEquals("5.6.7.8", updated.lastIp());
    assertTrue(repository.delete(".steve"));
    assertFalse(repository.findByNameLower(".steve").isPresent());
  }

  @Test
  void duplicateNameAndUuidAreRejected() {
    assertTrue(
        repository.insert(
            new NewAccount(
                "steve", "Steve", "h1", 1000L, "1.2.3.4", "uuid-1", AccountPlatform.BEDROCK)));
    assertFalse(repository.insert(new NewAccount("steve", "Steve", "h2", 1001L, "1.2.3.4")));
    assertFalse(
        repository.insert(
            new NewAccount(
                "alex", "Alex", "h3", 1002L, "1.2.3.4", "uuid-1", AccountPlatform.BEDROCK)));
  }

  @Test
  void insertLimitedEnforcesIpCap() {
    assertEquals(
        AccountRepository.InsertOutcome.INSERTED,
        repository.insertLimited(new NewAccount("a1", "A1", "h", 1000L, "9.9.9.9", null, null), 1));
    assertEquals(
        AccountRepository.InsertOutcome.IP_LIMIT,
        repository.insertLimited(new NewAccount("a2", "A2", "h", 1001L, "9.9.9.9", null, null), 1));
    assertEquals(
        AccountRepository.InsertOutcome.INSERTED,
        repository.insertLimited(new NewAccount("a3", "A3", "h", 1002L, "8.8.8.8", null, null), 1));
    assertEquals(
        AccountRepository.InsertOutcome.NAME_EXISTS,
        repository.insertLimited(new NewAccount("a1", "A1", "h", 1003L, "7.7.7.7", null, null), 1));
    assertEquals(
        AccountRepository.InsertOutcome.INSERTED,
        repository.insertLimited(
            new NewAccount("a4", "A4", "h", 1004L, "99.99.99.99", null, null), 0));
  }

  @Test
  void auditBatchInsertQueryAndPurge() {
    List<AuditEvent> events = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      events.add(new AuditEvent(1000L + i, AuditType.LOGIN_SUCCESS, "steve", "1.1.1.1", null));
    }
    repository.insertAuditEvents(events);
    List<AuditEvent> found = repository.findAuditLogsByName("steve", 20);
    assertEquals(5, found.size());
    assertEquals(1004L, found.get(0).at());
    int purged = repository.purgeAuditLogsOlderThan(1002L);
    assertEquals(2, purged);
    assertEquals(3, repository.findAuditLogsByName("steve", 20).size());
  }

  @Test
  void concurrentRegistrationsKeepSingleRow() throws Exception {
    int threads = 8;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger successes = new AtomicInteger();
    try {
      List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        final int index = i;
        futures.add(
            pool.submit(
                () -> {
                  try {
                    start.await();
                    if (repository.insert(
                        new NewAccount("race", "Race", "h" + index, 1000L, "1.1.1.1"))) {
                      successes.incrementAndGet();
                    }
                  } catch (Exception e) {
                    throw new RuntimeException(e);
                  }
                  return null;
                }));
      }
      start.countDown();
      for (java.util.concurrent.Future<?> future : futures) {
        future.get(10, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals(1, successes.get(), "exactly one insert must win");
    assertEquals(1, countRows("SELECT COUNT(*) FROM accounts;"));
  }

  @Test
  void failedConnectionIsReportedWithoutLeakingPassword() {
    MysqlSettings bad =
        new MysqlSettings(
            "127.0.0.1",
            1,
            "syauth_test",
            "syauth",
            "super-secret-password",
            "useSSL=false",
            new PoolSettings(1, 1, 500L, 600_000L, 1_800_000L));
    StorageException ex =
        assertThrows(
            StorageException.class,
            () ->
                DatabaseFactory.open(
                    DatabaseConfig.mysql(bad), java.util.logging.Logger.getLogger("test")));
    assertFalse(ex.getMessage().contains("super-secret-password"), "password must not leak");
    assertTrue(ex.getMessage().contains("127.0.0.1"), "diagnostics should name the endpoint");
  }

  @Test
  void poolEnforcesMaximumSizeAndRecovers() throws Exception {
    MysqlSettings smallPool =
        new MysqlSettings(
            MySqlTestSupport.settings().get().host(),
            MySqlTestSupport.settings().get().port(),
            MySqlTestSupport.settings().get().database(),
            MySqlTestSupport.settings().get().username(),
            MySqlTestSupport.settings().get().password(),
            "useSSL=false&serverTimezone=UTC",
            new PoolSettings(1, 1, 1_000L, 600_000L, 1_800_000L));
    StorageHandle small =
        DatabaseFactory.open(
            DatabaseConfig.mysql(smallPool), java.util.logging.Logger.getLogger("test"));
    try (Connection first = small.connectionSource().getConnection()) {
      assertNotNull(first);
      assertThrows(
          java.sql.SQLException.class,
          () -> small.connectionSource().getConnection(),
          "pool must enforce maximum-pool-size=1");
    }
    // After releasing the connection it becomes available again (reconnection works).
    try (Connection second = small.connectionSource().getConnection()) {
      assertTrue(second.isValid(2));
    }
    small.close();
  }

  @Test
  void dataSurvivesHandleCloseAndReopen() {
    assertTrue(repository.insert(new NewAccount("persist", "Persist", "h", 1000L, null)));
    MysqlSettings settings = MySqlTestSupport.settings().get();
    handle.close();
    handle =
        DatabaseFactory.open(
            DatabaseConfig.mysql(settings), java.util.logging.Logger.getLogger("test"));
    repository = handle.accountRepository();
    assertTrue(repository.findByNameLower("persist").isPresent());
  }

  private int countRows(String sql) {
    try (Connection conn = handle.connectionSource().getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery(sql)) {
      return rs.next() ? rs.getInt(1) : -1;
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }
}
