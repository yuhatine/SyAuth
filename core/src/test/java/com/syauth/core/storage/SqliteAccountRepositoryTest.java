package com.syauth.core.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.account.Account;
import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.account.NewAccount;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteAccountRepositoryTest {

  @Test
  void insertThenFind(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      NewAccount newAccount =
          new NewAccount("steve", "Steve", "$argon2id$v=19$...", 1700000000000L, "192.168.1.1");
      boolean inserted = repository.insert(newAccount);
      assertTrue(inserted);

      Optional<Account> found = repository.findByNameLower("steve");
      assertTrue(found.isPresent());
      Account account = found.get();
      assertEquals("steve", account.nameLower());
      assertEquals("Steve", account.realName());
      assertEquals("$argon2id$v=19$...", account.passwordHash());
      assertEquals(1700000000000L, account.registeredAt());
      assertEquals("192.168.1.1", account.registeredIp());
      assertNull(account.lastLoginAt());
      assertNull(account.lastIp());
    }
  }

  @Test
  void secondInsertWithSameNameLowerReturnsFalseAndKeepsFirst(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      NewAccount first =
          new NewAccount("steve", "Steve", "first-hash", 1700000000000L, "127.0.0.1");
      NewAccount second =
          new NewAccount("steve", "Steve2", "second-hash", 1700000050000L, "127.0.0.2");

      assertTrue(repository.insert(first));
      assertFalse(repository.insert(second));

      Optional<Account> found = repository.findByNameLower("steve");
      assertTrue(found.isPresent());
      assertEquals("first-hash", found.get().passwordHash());
      assertEquals("Steve", found.get().realName());
    }
  }

  @Test
  void nameNormalizerCollision(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      String key1 = NameNormalizer.toKey("Steve");
      String key2 = NameNormalizer.toKey("steve");
      assertEquals(key1, key2);

      NewAccount account1 = new NewAccount(key1, "Steve", "hash-steve", 1700000000000L, null);
      NewAccount account2 = new NewAccount(key2, "steve", "hash-lower", 1700000010000L, null);

      assertTrue(repository.insert(account1));
      assertFalse(repository.insert(account2));
    }
  }

  @Test
  void updatePasswordHash(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      NewAccount account = new NewAccount("alex", "Alex", "old-hash", 1700000000000L, null);
      repository.insert(account);

      boolean updated = repository.updatePasswordHash("alex", "new-rehashed");
      assertTrue(updated);

      Optional<Account> found = repository.findByNameLower("alex");
      assertTrue(found.isPresent());
      assertEquals("new-rehashed", found.get().passwordHash());

      assertFalse(repository.updatePasswordHash("nonexistent", "hash"));
    }
  }

  @Test
  void recordLogin(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      NewAccount account = new NewAccount("alex", "Alex", "hash", 1700000000000L, null);
      repository.insert(account);

      repository.recordLogin("alex", 1700000099000L, "10.0.0.1");

      Optional<Account> found = repository.findByNameLower("alex");
      assertTrue(found.isPresent());
      assertEquals(1700000099000L, found.get().lastLoginAt());
      assertEquals("10.0.0.1", found.get().lastIp());
    }
  }

  @Test
  void deleteAccount(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      NewAccount account = new NewAccount("alex", "Alex", "hash", 1700000000000L, null);
      repository.insert(account);

      assertTrue(repository.delete("alex"));
      assertFalse(repository.findByNameLower("alex").isPresent());
    }
  }

  @Test
  void deleteMissingAccountReturnsFalse(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      assertFalse(repository.delete("missing-user"));
    }
  }

  @Test
  void migratingFreshFileSetsUserVersionToFour(@TempDir Path tempDir) throws Exception {
    Path dbFile = tempDir.resolve("fresh.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      assertNotNull(repository);
    }

    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        Statement stmt = conn.createStatement()) {
      try (ResultSet rs = stmt.executeQuery("PRAGMA user_version;")) {
        assertTrue(rs.next());
        assertEquals(4, rs.getInt(1));
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_accounts_registered_ip';")) {
        assertTrue(rs.next(), "idx_accounts_registered_ip should exist");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_accounts_uuid';")) {
        assertTrue(rs.next(), "idx_accounts_uuid should exist");
      }
      try (ResultSet rs = stmt.executeQuery("PRAGMA table_info(accounts);")) {
        boolean uuidFound = false;
        boolean platformFound = false;
        while (rs.next()) {
          if ("uuid".equals(rs.getString("name"))) {
            uuidFound = true;
          }
          if ("platform".equals(rs.getString("name"))) {
            platformFound = true;
          }
        }
        assertTrue(uuidFound, "accounts.uuid column should exist");
        assertTrue(platformFound, "accounts.platform column should exist");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='table' AND name='audit_log';")) {
        assertTrue(rs.next(), "audit_log table should exist");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_audit_name_at';")) {
        assertTrue(rs.next(), "idx_audit_name_at should exist");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_audit_at';")) {
        assertTrue(rs.next(), "idx_audit_at should exist");
      }
    }
  }

  @Test
  void migratesChain1To4WithDataRetained(@TempDir Path tempDir) throws Exception {
    Path dbFile = tempDir.resolve("v1_chain.db");
    // Manually create schema version 1 and populate with a record
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          CREATE TABLE accounts (
            id            INTEGER PRIMARY KEY AUTOINCREMENT,
            name_lower    TEXT    NOT NULL UNIQUE,
            real_name     TEXT    NOT NULL,
            password_hash TEXT    NOT NULL,
            registered_at INTEGER NOT NULL,
            registered_ip TEXT,
            last_login_at INTEGER,
            last_ip       TEXT
          );
          """);
      stmt.execute("CREATE INDEX idx_accounts_last_ip ON accounts(last_ip);");
      stmt.execute(
          "INSERT INTO accounts (name_lower, real_name, password_hash, registered_at, registered_ip) "
              + "VALUES ('notch', 'Notch', 'hash-notch', 1700000000000, '1.2.3.4');");
      stmt.execute("PRAGMA user_version = 1;");
    }

    // Now open via repository to trigger migrations 2, 3 and 4
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      Optional<Account> found = repository.findByNameLower("notch");
      assertTrue(found.isPresent());
      Account account = found.get();
      assertEquals("notch", account.nameLower());
      assertEquals("Notch", account.realName());
      assertEquals("hash-notch", account.passwordHash());
      assertEquals(1700000000000L, account.registeredAt());
      assertEquals("1.2.3.4", account.registeredIp());
    }

    // Verify user_version is 4 and tables/indexes exist
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        Statement stmt = conn.createStatement()) {
      try (ResultSet rs = stmt.executeQuery("PRAGMA user_version;")) {
        assertTrue(rs.next());
        assertEquals(4, rs.getInt(1));
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_accounts_registered_ip';")) {
        assertTrue(rs.next(), "idx_accounts_registered_ip index must be present after migration");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_accounts_uuid';")) {
        assertTrue(rs.next(), "idx_accounts_uuid index must be present after migration");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='table' AND name='audit_log';")) {
        assertTrue(rs.next(), "audit_log table must be present after migration");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_audit_name_at';")) {
        assertTrue(rs.next(), "idx_audit_name_at must be present after migration");
      }
      try (ResultSet rs =
          stmt.executeQuery(
              "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_audit_at';")) {
        assertTrue(rs.next(), "idx_audit_at must be present after migration");
      }
    }
  }

  @Test
  void openingFileWithHigherUserVersionThrowsStorageException(@TempDir Path tempDir)
      throws Exception {
    Path dbFile = tempDir.resolve("future.db");
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        Statement stmt = conn.createStatement()) {
      stmt.execute("PRAGMA user_version = 99;");
    }

    StorageException ex =
        assertThrows(StorageException.class, () -> new SqliteAccountRepository(dbFile));
    assertTrue(ex.getMessage().contains("newer than supported version"));
  }

  @Test
  void insertLimitedOutcomes(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("limited.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      String ip = "192.168.1.10";
      NewAccount acc1 = new NewAccount("user1", "User1", "h1", 1000L, ip);
      assertEquals(AccountRepository.InsertOutcome.INSERTED, repository.insertLimited(acc1, 2));

      // Duplicate name
      NewAccount acc1Dup = new NewAccount("user1", "User1", "h1", 1000L, ip);
      assertEquals(
          AccountRepository.InsertOutcome.NAME_EXISTS, repository.insertLimited(acc1Dup, 2));

      // 2nd account from same IP with limit 2 -> INSERTED
      NewAccount acc2 = new NewAccount("user2", "User2", "h2", 2000L, ip);
      assertEquals(AccountRepository.InsertOutcome.INSERTED, repository.insertLimited(acc2, 2));

      // 3rd account from same IP with limit 2 -> IP_LIMIT
      NewAccount acc3 = new NewAccount("user3", "User3", "h3", 3000L, ip);
      assertEquals(AccountRepository.InsertOutcome.IP_LIMIT, repository.insertLimited(acc3, 2));

      // Limit 0 or negative bypasses IP check
      NewAccount acc4 = new NewAccount("user4", "User4", "h4", 4000L, ip);
      assertEquals(AccountRepository.InsertOutcome.INSERTED, repository.insertLimited(acc4, 0));
    }
  }

  @Test
  void insertLimitedConcurrencyTest(@TempDir Path tempDir) throws Exception {
    Path dbFile = tempDir.resolve("concurrent.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      String ip = "10.0.0.50";
      int limit = 3;
      int threads = 10;
      java.util.concurrent.ExecutorService pool =
          java.util.concurrent.Executors.newFixedThreadPool(threads);
      java.util.concurrent.CountDownLatch startLatch = new java.util.concurrent.CountDownLatch(1);
      java.util.concurrent.atomic.AtomicInteger insertedCount =
          new java.util.concurrent.atomic.AtomicInteger();
      java.util.concurrent.atomic.AtomicInteger ipLimitCount =
          new java.util.concurrent.atomic.AtomicInteger();

      java.util.List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
      for (int i = 0; i < threads; i++) {
        final int id = i;
        futures.add(
            pool.submit(
                () -> {
                  try {
                    startLatch.await();
                    NewAccount acc =
                        new NewAccount(
                            "concurrent" + id, "Concurrent" + id, "hash" + id, 1000L + id, ip);
                    AccountRepository.InsertOutcome outcome = repository.insertLimited(acc, limit);
                    if (outcome == AccountRepository.InsertOutcome.INSERTED) {
                      insertedCount.incrementAndGet();
                    } else if (outcome == AccountRepository.InsertOutcome.IP_LIMIT) {
                      ipLimitCount.incrementAndGet();
                    }
                  } catch (Exception e) {
                    throw new RuntimeException(e);
                  }
                }));
      }

      startLatch.countDown();
      for (java.util.concurrent.Future<?> f : futures) {
        f.get(10, java.util.concurrent.TimeUnit.SECONDS);
      }
      pool.shutdown();

      assertEquals(3, insertedCount.get(), "Exactly 3 accounts should have been inserted");
      assertEquals(7, ipLimitCount.get(), "Remaining 7 attempts should have hit IP limit");
    }
  }

  @Test
  void batchWriteAndReadBackAuditEvents(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("audit_test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      List<com.syauth.core.audit.AuditEvent> events =
          List.of(
              new com.syauth.core.audit.AuditEvent(
                  1000L, com.syauth.core.audit.AuditType.REGISTER, "alex", "1.1.1.1", null),
              new com.syauth.core.audit.AuditEvent(
                  2000L, com.syauth.core.audit.AuditType.LOGIN_SUCCESS, "alex", "1.1.1.1", null),
              new com.syauth.core.audit.AuditEvent(
                  3000L, com.syauth.core.audit.AuditType.PASSWORD_CHANGED, "alex", "1.1.1.1", null),
              new com.syauth.core.audit.AuditEvent(
                  4000L, com.syauth.core.audit.AuditType.REGISTER, "steve", "2.2.2.2", null));

      repository.insertAuditEvents(events);

      List<com.syauth.core.audit.AuditEvent> alexLogs = repository.findAuditLogsByName("alex", 10);
      assertEquals(3, alexLogs.size());
      // Newest first
      assertEquals(3000L, alexLogs.get(0).at());
      assertEquals(com.syauth.core.audit.AuditType.PASSWORD_CHANGED, alexLogs.get(0).type());
      assertEquals(2000L, alexLogs.get(1).at());
      assertEquals(com.syauth.core.audit.AuditType.LOGIN_SUCCESS, alexLogs.get(1).type());
      assertEquals(1000L, alexLogs.get(2).at());
      assertEquals(com.syauth.core.audit.AuditType.REGISTER, alexLogs.get(2).type());

      // Limit capping works
      List<com.syauth.core.audit.AuditEvent> cappedLogs = repository.findAuditLogsByName("alex", 2);
      assertEquals(2, cappedLogs.size());
      assertEquals(3000L, cappedLogs.get(0).at());
      assertEquals(2000L, cappedLogs.get(1).at());
    }
  }

  @Test
  void retentionPurgeDeletesOnlyOldRows(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("purge_test.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      List<com.syauth.core.audit.AuditEvent> events =
          List.of(
              new com.syauth.core.audit.AuditEvent(
                  1000L, com.syauth.core.audit.AuditType.LOGIN_FAILURE, "target", "1.1.1.1", null),
              new com.syauth.core.audit.AuditEvent(
                  5000L, com.syauth.core.audit.AuditType.LOGIN_FAILURE, "target", "1.1.1.1", null),
              new com.syauth.core.audit.AuditEvent(
                  10000L,
                  com.syauth.core.audit.AuditType.LOGIN_SUCCESS,
                  "target",
                  "1.1.1.1",
                  null));

      repository.insertAuditEvents(events);

      // Purge entries older than 6000L
      int deleted = repository.purgeAuditLogsOlderThan(6000L);
      assertEquals(2, deleted);

      List<com.syauth.core.audit.AuditEvent> remaining =
          repository.findAuditLogsByName("target", 10);
      assertEquals(1, remaining.size());
      assertEquals(10000L, remaining.get(0).at());
    }
  }

  @Test
  void storesAndFindsBedrockIdentity(@TempDir Path tempDir) {
    Path dbFile = tempDir.resolve("uuid.db");
    try (SqliteAccountRepository repository = new SqliteAccountRepository(dbFile)) {
      NewAccount bedrock =
          new NewAccount(
              "steve",
              "Steve",
              "$argon2id$hash",
              1000L,
              "1.2.3.4",
              "uuid-1",
              AccountPlatform.BEDROCK);
      assertTrue(repository.insert(bedrock));

      Optional<Account> byUuid = repository.findByUuid("uuid-1");
      assertTrue(byUuid.isPresent());
      assertEquals("uuid-1", byUuid.get().uuid());
      assertEquals(AccountPlatform.BEDROCK, byUuid.get().platform());
      assertTrue(byUuid.get().bedrock());

      // A different visible name cannot reuse an existing identity UUID.
      assertFalse(
          repository.insert(
              new NewAccount(
                  "alex",
                  "Alex",
                  "$argon2id$hash2",
                  1001L,
                  "1.2.3.4",
                  "uuid-1",
                  AccountPlatform.BEDROCK)));
      assertFalse(repository.findByUuid("uuid-missing").isPresent());

      // Legacy Java accounts carry no identity metadata.
      assertTrue(
          repository.insert(new NewAccount("java", "Java", "$argon2id$hash3", 1002L, "1.2.3.4")));
      Account javaAccount = repository.findByNameLower("java").orElseThrow();
      assertNull(javaAccount.uuid());
      assertNull(javaAccount.platform());
      assertFalse(javaAccount.bedrock());
      assertFalse(repository.findByUuid(javaAccount.uuid() == null ? "x" : "x").isPresent());
    }
  }
}
