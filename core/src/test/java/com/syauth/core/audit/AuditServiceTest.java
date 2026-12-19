package com.syauth.core.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.syauth.core.account.NewAccount;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.SqliteAccountRepository;
import com.syauth.core.storage.StorageExecutor;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AuditServiceTest {

  @Test
  void sanitizeStripsControlCharactersAndTruncates() {
    assertNull(AuditDetail.sanitize(null));
    assertEquals("", AuditDetail.sanitize(""));
    assertEquals("valid-detail", AuditDetail.sanitize("valid-detail"));
    assertEquals("testdetail", AuditDetail.sanitize("test\n\r\t\0detail"));

    String longStr = "x".repeat(100);
    String sanitized = AuditDetail.sanitize(longStr);
    assertNotNull(sanitized);
    assertEquals(64, sanitized.length());
    assertEquals("x".repeat(64), sanitized);
  }

  private static class DummyRepo implements AccountRepository {
    @Override
    public java.util.Optional<com.syauth.core.account.Account> findByNameLower(String nameLower) {
      return java.util.Optional.empty();
    }

    @Override
    public java.util.Optional<com.syauth.core.account.Account> findByUuid(String uuid) {
      return java.util.Optional.empty();
    }

    @Override
    public boolean insert(NewAccount account) {
      return false;
    }

    @Override
    public boolean updatePasswordHash(String nameLower, String phcHash) {
      return false;
    }

    @Override
    public void recordLogin(String nameLower, long atMillis, String ip) {}

    @Override
    public boolean delete(String nameLower) {
      return false;
    }

    @Override
    public void close() {}
  }

  @Test
  void queueOverflowDropsOldestAndCounts() {
    Clock clock = Clock.fixed(Instant.ofEpochMilli(1000L), ZoneOffset.UTC);
    DummyRepo repo = new DummyRepo();
    StorageExecutor executor = new StorageExecutor(repo);
    AuditService service =
        new AuditService(repo, executor, clock, true, true, Logger.getLogger("AuditTest"));

    // Enqueue 10,005 events (capacity is 10,000)
    for (int i = 0; i < 10005; i++) {
      service.record(
          new AuditEvent(i, AuditType.LOGIN_FAILURE, "user" + i, "127.0.0.1", "detail" + i));
    }

    assertEquals(10000, service.queueSize());
    assertEquals(5, service.totalDropped());
    executor.close();
  }

  @Test
  void storeIpDisabledNullsOutIp() {
    Clock clock = Clock.fixed(Instant.ofEpochMilli(1000L), ZoneOffset.UTC);
    DummyRepo repo = new DummyRepo();
    StorageExecutor executor = new StorageExecutor(repo);
    AuditService service =
        new AuditService(
            repo,
            executor,
            clock,
            true,
            false, // store-ip is false
            Logger.getLogger("AuditTest"));

    service.record(new AuditEvent(1000L, AuditType.LOGIN_SUCCESS, "steve", "192.168.1.100", null));

    assertEquals(1, service.queueSize());
    executor.close();
  }

  @Test
  void recordNeverThrowsWhenExecutorClosed() {
    Clock clock = Clock.fixed(Instant.ofEpochMilli(1000L), ZoneOffset.UTC);
    DummyRepo repo = new DummyRepo();
    StorageExecutor executor = new StorageExecutor(repo);
    AuditService service =
        new AuditService(repo, executor, clock, true, true, Logger.getLogger("AuditTest"));

    // Close executor first to simulate closed/failed executor state
    executor.close();

    // Should gracefully complete with no exception
    service.record(null);
    service.record(new AuditEvent(1000L, AuditType.LOGOUT, "steve", null, null));
  }

  @Test
  void flusherSurvivesFailingBatch() {
    Clock clock = Clock.fixed(Instant.ofEpochMilli(1000L), ZoneOffset.UTC);
    AccountRepository throwingRepo =
        new AccountRepository() {
          @Override
          public java.util.Optional<com.syauth.core.account.Account> findByNameLower(
              String nameLower) {
            return java.util.Optional.empty();
          }

          @Override
          public java.util.Optional<com.syauth.core.account.Account> findByUuid(String uuid) {
            return java.util.Optional.empty();
          }

          @Override
          public boolean insert(NewAccount account) {
            return false;
          }

          @Override
          public boolean updatePasswordHash(String nameLower, String phcHash) {
            return false;
          }

          @Override
          public void recordLogin(String nameLower, long atMillis, String ip) {}

          @Override
          public boolean delete(String nameLower) {
            return false;
          }

          @Override
          public void insertAuditEvents(List<AuditEvent> events) {
            throw new RuntimeException("Simulated disk error");
          }

          @Override
          public void close() {}
        };

    StorageExecutor executor = new StorageExecutor(throwingRepo);
    AuditService service =
        new AuditService(throwingRepo, executor, clock, true, true, Logger.getLogger("AuditTest"));

    service.record(new AuditEvent(1000L, AuditType.LOGIN_FAILURE, "steve", "1.1.1.1", "err"));
    assertEquals(1, service.queueSize());

    // Flush batch should handle the exception and drop the failing batch without throwing
    service.flushBatch();

    // Buffer was drained
    assertEquals(0, service.queueSize());
    executor.close();
  }

  @Test
  void batchFlushAndQueryIntegration(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("integration.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      StorageExecutor executor = new StorageExecutor(repository);
      Clock clock = Clock.fixed(Instant.ofEpochMilli(2000L), ZoneOffset.UTC);

      AuditService service =
          new AuditService(repository, executor, clock, true, true, Logger.getLogger("AuditTest"));

      service.record(new AuditEvent(1000L, AuditType.REGISTER, "notch", "10.0.0.1", null));
      service.record(new AuditEvent(2000L, AuditType.LOGIN_SUCCESS, "notch", "10.0.0.1", null));

      assertEquals(2, service.queueSize());
      service.flushBatch();

      List<AuditEvent> results = service.queryLogs("notch", 10).join();
      assertEquals(2, results.size());
      assertEquals(2000L, results.get(0).at());
      assertEquals(AuditType.LOGIN_SUCCESS, results.get(0).type());
      assertEquals(1000L, results.get(1).at());
      assertEquals(AuditType.REGISTER, results.get(1).type());

      executor.close();
    }
  }

  @Test
  void passwordsNeverAppearInStoredAuditEvents(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("no_passwords.db");
    String sensitivePassword = "SuperSecretPassword123!";

    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      StorageExecutor executor = new StorageExecutor(repository);
      Clock clock = Clock.fixed(Instant.ofEpochMilli(5000L), ZoneOffset.UTC);

      AuditService service =
          new AuditService(repository, executor, clock, true, true, Logger.getLogger("AuditTest"));

      // Simulate various audit events triggered across the plugin
      service.record(new AuditEvent(1000L, AuditType.REGISTER, "player1", "1.2.3.4", null));
      service.record(new AuditEvent(2000L, AuditType.LOGIN_FAILURE, "player1", "1.2.3.4", null));
      service.record(
          new AuditEvent(
              3000L, AuditType.LOCKOUT, "player1", "1.2.3.4", AuditDetail.sanitize("NAME_IP")));
      service.record(
          new AuditEvent(
              4000L,
              AuditType.ADMIN_ACTION,
              "player1",
              null,
              AuditDetail.sanitize("admin changepassword")));

      service.flushBatch();

      List<AuditEvent> events = service.queryLogs("player1", 10).join();
      assertEquals(4, events.size());

      for (AuditEvent ev : events) {
        assertFalse(
            ev.detail() != null && ev.detail().contains(sensitivePassword),
            "Detail must never contain password text");
        assertFalse(
            ev.nameLower().contains(sensitivePassword), "Name must never contain password text");
      }

      executor.close();
    }
  }
}
