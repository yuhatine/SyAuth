package com.syauth.core.storage;

import com.syauth.core.account.Account;
import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.NewAccount;
import com.syauth.core.audit.AuditEvent;
import com.syauth.core.audit.AuditType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** SQLite implementation of {@link AccountRepository}. */
public final class SqliteAccountRepository implements AccountRepository {

  public static final int CURRENT_SCHEMA_VERSION = 4;

  private final Connection connection;

  public SqliteAccountRepository(Path databaseFile) {
    Objects.requireNonNull(databaseFile, "databaseFile cannot be null");

    try {
      Class.forName("org.sqlite.JDBC");
    } catch (ClassNotFoundException | LinkageError e) {
      throw new StorageException(
          "SQLite driver (org.sqlite.JDBC) is missing from the server environment.", e);
    }

    Path parent = databaseFile.getParent();
    if (parent != null && !Files.exists(parent)) {
      try {
        Files.createDirectories(parent);
      } catch (IOException e) {
        throw new StorageException("Failed to create parent directory for SQLite database", e);
      }
    }

    String url = "jdbc:sqlite:" + databaseFile.toAbsolutePath();
    Connection conn = null;
    try {
      conn = DriverManager.getConnection(url);
      this.connection = conn;
      applyPragmas();
      runMigrations();
    } catch (Throwable t) {
      if (conn != null) {
        try {
          conn.close();
        } catch (SQLException ignored) {
        }
      }
      if (t instanceof StorageException se) {
        throw se;
      }
      throw new StorageException("Failed to initialize SQLite database at " + databaseFile, t);
    }
  }

  private void applyPragmas() throws SQLException {
    try (Statement stmt = connection.createStatement()) {
      stmt.execute("PRAGMA journal_mode=WAL;");
      stmt.execute("PRAGMA synchronous=FULL;");
      stmt.execute("PRAGMA foreign_keys=ON;");
      stmt.execute("PRAGMA busy_timeout=5000;");
    }
  }

  private void runMigrations() throws SQLException {
    int currentVersion = getSchemaVersion();

    if (currentVersion > CURRENT_SCHEMA_VERSION) {
      throw new StorageException(
          "Database version "
              + currentVersion
              + " is newer than supported version "
              + CURRENT_SCHEMA_VERSION);
    }

    if (currentVersion < 1) {
      applyMigration1();
    }
    if (currentVersion < 2) {
      applyMigration2();
    }
    if (currentVersion < 3) {
      applyMigration3();
    }
    if (currentVersion < 4) {
      applyMigration4();
    }
  }

  private void applyMigration4() throws SQLException {
    boolean originalAutoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      try (Statement stmt = connection.createStatement()) {
        stmt.execute("ALTER TABLE accounts ADD COLUMN uuid TEXT;");
        stmt.execute("ALTER TABLE accounts ADD COLUMN platform TEXT;");
        stmt.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_accounts_uuid ON accounts(uuid) WHERE uuid IS NOT NULL;");
        stmt.execute("PRAGMA user_version = 4;");
      }
      connection.commit();
    } catch (SQLException e) {
      connection.rollback();
      throw e;
    } finally {
      connection.setAutoCommit(originalAutoCommit);
    }
  }

  private int getSchemaVersion() throws SQLException {
    try (Statement stmt = connection.createStatement();
        ResultSet rs = stmt.executeQuery("PRAGMA user_version;")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  private void applyMigration1() throws SQLException {
    boolean originalAutoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      try (Statement stmt = connection.createStatement()) {
        stmt.execute(
            """
            CREATE TABLE IF NOT EXISTS accounts (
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
        stmt.execute("CREATE INDEX IF NOT EXISTS idx_accounts_last_ip ON accounts(last_ip);");
        stmt.execute("PRAGMA user_version = 1;");
      }
      connection.commit();
    } catch (SQLException e) {
      connection.rollback();
      throw e;
    } finally {
      connection.setAutoCommit(originalAutoCommit);
    }
  }

  private void applyMigration2() throws SQLException {
    boolean originalAutoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      try (Statement stmt = connection.createStatement()) {
        stmt.execute(
            "CREATE INDEX IF NOT EXISTS idx_accounts_registered_ip ON accounts(registered_ip);");
        stmt.execute("PRAGMA user_version = 2;");
      }
      connection.commit();
    } catch (SQLException e) {
      connection.rollback();
      throw e;
    } finally {
      connection.setAutoCommit(originalAutoCommit);
    }
  }

  private void applyMigration3() throws SQLException {
    boolean originalAutoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      try (Statement stmt = connection.createStatement()) {
        stmt.execute(
            """
            CREATE TABLE IF NOT EXISTS audit_log (
              id         INTEGER PRIMARY KEY AUTOINCREMENT,
              at         INTEGER NOT NULL,
              event      TEXT    NOT NULL,
              name_lower TEXT,
              ip         TEXT,
              detail     TEXT
            );
            """);
        stmt.execute("CREATE INDEX IF NOT EXISTS idx_audit_name_at ON audit_log(name_lower, at);");
        stmt.execute("CREATE INDEX IF NOT EXISTS idx_audit_at ON audit_log(at);");
        stmt.execute("PRAGMA user_version = 3;");
      }
      connection.commit();
    } catch (SQLException e) {
      connection.rollback();
      throw e;
    } finally {
      connection.setAutoCommit(originalAutoCommit);
    }
  }

  @Override
  public Optional<Account> findByNameLower(String nameLower) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    String sql =
        """
        SELECT id, name_lower, real_name, password_hash, registered_at, registered_ip, last_login_at, last_ip, uuid, platform
        FROM accounts
        WHERE name_lower = ?;
        """;
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, nameLower);
      try (ResultSet rs = stmt.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(readAccount(rs));
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to lookup account by name: " + nameLower, e);
    }
  }

  @Override
  public Optional<Account> findByUuid(String uuid) {
    Objects.requireNonNull(uuid, "uuid cannot be null");
    String sql =
        """
        SELECT id, name_lower, real_name, password_hash, registered_at, registered_ip, last_login_at, last_ip, uuid, platform
        FROM accounts
        WHERE uuid = ?;
        """;
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, uuid);
      try (ResultSet rs = stmt.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(readAccount(rs));
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to lookup account by platform identity", e);
    }
  }

  private Account readAccount(ResultSet rs) throws SQLException {
    long id = rs.getLong("id");
    String lower = rs.getString("name_lower");
    String real = rs.getString("real_name");
    String hash = rs.getString("password_hash");
    long registeredAt = rs.getLong("registered_at");
    String registeredIp = rs.getString("registered_ip");
    long lastLoginVal = rs.getLong("last_login_at");
    Long lastLoginAt = rs.wasNull() ? null : lastLoginVal;
    String lastIp = rs.getString("last_ip");
    String uuid = rs.getString("uuid");
    String platformRaw = rs.getString("platform");
    AccountPlatform platform;
    try {
      platform = AccountPlatform.fromDb(platformRaw);
    } catch (IllegalArgumentException e) {
      throw new StorageException("Unknown account platform: " + platformRaw, e);
    }

    return new Account(
        id, lower, real, hash, registeredAt, registeredIp, lastLoginAt, lastIp, uuid, platform);
  }

  private static boolean isUuidConflict(SQLException e) {
    String message = e.getMessage();
    return message != null && message.contains("accounts.uuid");
  }

  @Override
  public boolean insert(NewAccount account) {
    Objects.requireNonNull(account, "account cannot be null");
    String sql =
        """
        INSERT INTO accounts (name_lower, real_name, password_hash, registered_at, registered_ip, uuid, platform)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT(name_lower) DO NOTHING;
        """;
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, account.nameLower());
      stmt.setString(2, account.realName());
      stmt.setString(3, account.passwordHash());
      stmt.setLong(4, account.registeredAt());
      if (account.registeredIp() != null) {
        stmt.setString(5, account.registeredIp());
      } else {
        stmt.setNull(5, Types.VARCHAR);
      }
      setIdentity(stmt, 6, account);
      return stmt.executeUpdate() > 0;
    } catch (SQLException e) {
      if (isUuidConflict(e)) {
        return false;
      }
      throw new StorageException("Failed to insert account for " + account.nameLower(), e);
    }
  }

  private static void setIdentity(PreparedStatement stmt, int index, NewAccount account)
      throws SQLException {
    if (account.uuid() != null) {
      stmt.setString(index, account.uuid());
    } else {
      stmt.setNull(index, Types.VARCHAR);
    }
    if (account.platform() != null) {
      stmt.setString(index + 1, account.platform().name());
    } else {
      stmt.setNull(index + 1, Types.VARCHAR);
    }
  }

  @Override
  public synchronized InsertOutcome insertLimited(NewAccount account, int maxPerIp) {
    Objects.requireNonNull(account, "account cannot be null");
    if (maxPerIp <= 0 || account.registeredIp() == null) {
      return insert(account) ? InsertOutcome.INSERTED : InsertOutcome.NAME_EXISTS;
    }

    String sql =
        """
        INSERT INTO accounts (name_lower, real_name, password_hash, registered_at, registered_ip, uuid, platform)
        SELECT ?, ?, ?, ?, ?, ?, ?
        WHERE NOT EXISTS (SELECT 1 FROM accounts WHERE name_lower = ?)
          AND (SELECT COUNT(*) FROM accounts WHERE registered_ip = ?) < ?;
        """;
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, account.nameLower());
      stmt.setString(2, account.realName());
      stmt.setString(3, account.passwordHash());
      stmt.setLong(4, account.registeredAt());
      stmt.setString(5, account.registeredIp());
      setIdentity(stmt, 6, account);
      stmt.setString(8, account.nameLower());
      stmt.setString(9, account.registeredIp());
      stmt.setInt(10, maxPerIp);
      int rows = stmt.executeUpdate();
      if (rows > 0) {
        return InsertOutcome.INSERTED;
      }
    } catch (SQLException e) {
      if (isUuidConflict(e)) {
        return InsertOutcome.NAME_EXISTS;
      }
      throw new StorageException("Failed to insert limited account for " + account.nameLower(), e);
    }

    String checkNameSql = "SELECT 1 FROM accounts WHERE name_lower = ?;";
    try (PreparedStatement stmt = connection.prepareStatement(checkNameSql)) {
      stmt.setString(1, account.nameLower());
      try (ResultSet rs = stmt.executeQuery()) {
        if (rs.next()) {
          return InsertOutcome.NAME_EXISTS;
        }
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to check existing name for " + account.nameLower(), e);
    }

    return InsertOutcome.IP_LIMIT;
  }

  @Override
  public boolean updatePasswordHash(String nameLower, String phcHash) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    Objects.requireNonNull(phcHash, "phcHash cannot be null");
    String sql = "UPDATE accounts SET password_hash = ? WHERE name_lower = ?;";
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, phcHash);
      stmt.setString(2, nameLower);
      return stmt.executeUpdate() > 0;
    } catch (SQLException e) {
      throw new StorageException("Failed to update password hash for " + nameLower, e);
    }
  }

  @Override
  public void recordLogin(String nameLower, long atMillis, String ip) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    String sql = "UPDATE accounts SET last_login_at = ?, last_ip = ? WHERE name_lower = ?;";
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setLong(1, atMillis);
      if (ip != null) {
        stmt.setString(2, ip);
      } else {
        stmt.setNull(2, Types.VARCHAR);
      }
      stmt.setString(3, nameLower);
      stmt.executeUpdate();
    } catch (SQLException e) {
      throw new StorageException("Failed to record login for " + nameLower, e);
    }
  }

  @Override
  public boolean delete(String nameLower) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    String sql = "DELETE FROM accounts WHERE name_lower = ?;";
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, nameLower);
      return stmt.executeUpdate() > 0;
    } catch (SQLException e) {
      throw new StorageException("Failed to delete account for " + nameLower, e);
    }
  }

  @Override
  public void insertAuditEvents(List<AuditEvent> events) {
    if (events == null || events.isEmpty()) {
      return;
    }
    String sql =
        "INSERT INTO audit_log (at, event, name_lower, ip, detail) VALUES (?, ?, ?, ?, ?);";
    boolean originalAutoCommit = true;
    try {
      originalAutoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      try (PreparedStatement stmt = connection.prepareStatement(sql)) {
        for (AuditEvent event : events) {
          stmt.setLong(1, event.at());
          stmt.setString(2, event.type().name());
          stmt.setString(3, event.nameLower());
          stmt.setString(4, event.ip());
          stmt.setString(5, event.detail());
          stmt.addBatch();
        }
        stmt.executeBatch();
      }
      connection.commit();
    } catch (SQLException e) {
      try {
        connection.rollback();
      } catch (SQLException ignored) {
      }
      throw new StorageException("Failed to insert batch of " + events.size() + " audit events", e);
    } finally {
      try {
        connection.setAutoCommit(originalAutoCommit);
      } catch (SQLException ignored) {
      }
    }
  }

  @Override
  public List<AuditEvent> findAuditLogsByName(String nameLower, int limit) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    int effectiveLimit = Math.max(1, Math.min(limit, 20));
    String sql =
        """
        SELECT at, event, name_lower, ip, detail
        FROM audit_log
        WHERE name_lower = ?
        ORDER BY at DESC, id DESC
        LIMIT ?;
        """;
    List<AuditEvent> list = new ArrayList<>();
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setString(1, nameLower);
      stmt.setInt(2, effectiveLimit);
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          long at = rs.getLong("at");
          String eventStr = rs.getString("event");
          AuditType type;
          try {
            type = AuditType.valueOf(eventStr);
          } catch (IllegalArgumentException e) {
            type = AuditType.LOGIN_FAILURE;
          }
          String name = rs.getString("name_lower");
          String ip = rs.getString("ip");
          String detail = rs.getString("detail");
          list.add(new AuditEvent(at, type, name, ip, detail));
        }
      }
      return Collections.unmodifiableList(list);
    } catch (SQLException e) {
      throw new StorageException("Failed to query audit log for name: " + nameLower, e);
    }
  }

  @Override
  public int purgeAuditLogsOlderThan(long epochMillis) {
    String sql = "DELETE FROM audit_log WHERE at < ?;";
    try (PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.setLong(1, epochMillis);
      return stmt.executeUpdate();
    } catch (SQLException e) {
      throw new StorageException("Failed to purge audit log entries older than " + epochMillis, e);
    }
  }

  @Override
  public void close() {
    try {
      if (!connection.isClosed()) {
        connection.close();
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to close SQLite connection", e);
    }
  }
}
