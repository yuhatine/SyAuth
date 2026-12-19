package com.syauth.core.storage;

import com.syauth.core.account.Account;
import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.NewAccount;
import com.syauth.core.audit.AuditEvent;
import com.syauth.core.audit.AuditType;
import java.sql.Connection;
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

/**
 * MySQL/MariaDB implementation of {@link AccountRepository}.
 *
 * <p>Uses the same schema layout as the SQLite repository with MySQL dialect SQL. All statements
 * are {@link PreparedStatement}s; identifiers never come from user input. Schema creation is
 * idempotent ({@code CREATE TABLE/INDEX IF NOT EXISTS}) and a {@code syauth_meta} table records the
 * schema version, mirroring SQLite's {@code PRAGMA user_version}.
 */
public final class MySQLAccountRepository implements AccountRepository {

  /** Current MySQL schema version recorded in {@code syauth_meta}. */
  public static final int CURRENT_SCHEMA_VERSION = 1;

  private final ConnectionSource connectionSource;
  private final AutoCloseable closeable;

  public MySQLAccountRepository(ConnectionSource connectionSource, AutoCloseable closeable) {
    this.connectionSource = Objects.requireNonNull(connectionSource, "connectionSource");
    this.closeable = closeable;
    ensureSchema();
  }

  private void ensureSchema() {
    String[] statements =
        new String[] {
          """
          CREATE TABLE IF NOT EXISTS accounts (
            id            BIGINT AUTO_INCREMENT PRIMARY KEY,
            name_lower    VARCHAR(64)  NOT NULL,
            real_name     VARCHAR(64)  NOT NULL,
            password_hash VARCHAR(512) NOT NULL,
            registered_at BIGINT       NOT NULL,
            registered_ip VARCHAR(64)  NULL,
            last_login_at BIGINT       NULL,
            last_ip       VARCHAR(64)  NULL,
            uuid          VARCHAR(64)  NULL,
            platform      VARCHAR(16)  NULL,
            UNIQUE KEY uq_accounts_name (name_lower),
            UNIQUE KEY uq_accounts_uuid (uuid),
            KEY idx_accounts_last_ip (last_ip),
            KEY idx_accounts_registered_ip (registered_ip)
          ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
          """,
          """
          CREATE TABLE IF NOT EXISTS audit_log (
            id         BIGINT AUTO_INCREMENT PRIMARY KEY,
            at         BIGINT       NOT NULL,
            event      VARCHAR(64)  NOT NULL,
            name_lower VARCHAR(64)  NULL,
            ip         VARCHAR(64)  NULL,
            detail     VARCHAR(512) NULL,
            KEY idx_audit_name_at (name_lower, at),
            KEY idx_audit_at (at)
          ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
          """,
          """
          CREATE TABLE IF NOT EXISTS syauth_meta (
            meta_key   VARCHAR(64)  PRIMARY KEY,
            meta_value VARCHAR(255) NOT NULL
          ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
          """,
          "INSERT IGNORE INTO syauth_meta (meta_key, meta_value) VALUES ('schema_version', '"
              + CURRENT_SCHEMA_VERSION
              + "');"
        };

    try (Connection conn = connectionSource.getConnection();
        Statement stmt = conn.createStatement()) {
      for (String sql : statements) {
        stmt.execute(sql);
      }
      int stored = readSchemaVersion(stmt);
      if (stored > CURRENT_SCHEMA_VERSION) {
        throw new StorageException(
            "Database version "
                + stored
                + " is newer than supported version "
                + CURRENT_SCHEMA_VERSION);
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to initialize MySQL schema", e);
    }
  }

  private int readSchemaVersion(Statement stmt) throws SQLException {
    try (ResultSet rs =
        stmt.executeQuery(
            "SELECT meta_value FROM syauth_meta WHERE meta_key = 'schema_version';")) {
      return rs.next() ? Integer.parseInt(rs.getString(1).trim()) : 0;
    } catch (NumberFormatException e) {
      throw new StorageException("Corrupt syauth_meta schema_version value", e);
    }
  }

  @Override
  public Optional<Account> findByNameLower(String nameLower) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    String sql =
        "SELECT id, name_lower, real_name, password_hash, registered_at, registered_ip,"
            + " last_login_at, last_ip, uuid, platform FROM accounts WHERE name_lower = ?;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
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
        "SELECT id, name_lower, real_name, password_hash, registered_at, registered_ip,"
            + " last_login_at, last_ip, uuid, platform FROM accounts WHERE uuid = ?;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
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
    AccountPlatform platform;
    try {
      platform = AccountPlatform.fromDb(rs.getString("platform"));
    } catch (IllegalArgumentException e) {
      throw new StorageException("Unknown account platform", e);
    }
    return new Account(
        id, lower, real, hash, registeredAt, registeredIp, lastLoginAt, lastIp, uuid, platform);
  }

  private static boolean isDuplicateKey(SQLException e) {
    String sqlState = e.getSQLState();
    return "23000".equals(sqlState) || "23505".equals(sqlState);
  }

  @Override
  public boolean insert(NewAccount account) {
    Objects.requireNonNull(account, "account cannot be null");
    String sql =
        "INSERT IGNORE INTO accounts (name_lower, real_name, password_hash, registered_at,"
            + " registered_ip, uuid, platform) VALUES (?, ?, ?, ?, ?, ?, ?);";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      bindInsert(stmt, account);
      return stmt.executeUpdate() > 0;
    } catch (SQLException e) {
      if (isDuplicateKey(e)) {
        return false;
      }
      throw new StorageException("Failed to insert account for " + account.nameLower(), e);
    }
  }

  private static void bindInsert(PreparedStatement stmt, NewAccount account) throws SQLException {
    stmt.setString(1, account.nameLower());
    stmt.setString(2, account.realName());
    stmt.setString(3, account.passwordHash());
    stmt.setLong(4, account.registeredAt());
    if (account.registeredIp() != null) {
      stmt.setString(5, account.registeredIp());
    } else {
      stmt.setNull(5, Types.VARCHAR);
    }
    if (account.uuid() != null) {
      stmt.setString(6, account.uuid());
    } else {
      stmt.setNull(6, Types.VARCHAR);
    }
    if (account.platform() != null) {
      stmt.setString(7, account.platform().name());
    } else {
      stmt.setNull(7, Types.VARCHAR);
    }
  }

  @Override
  public InsertOutcome insertLimited(NewAccount account, int maxPerIp) {
    Objects.requireNonNull(account, "account cannot be null");
    if (maxPerIp <= 0 || account.registeredIp() == null) {
      return insert(account) ? InsertOutcome.INSERTED : InsertOutcome.NAME_EXISTS;
    }

    String sql =
        "INSERT IGNORE INTO accounts (name_lower, real_name, password_hash, registered_at,"
            + " registered_ip, uuid, platform) SELECT ?, ?, ?, ?, ?, ?, ?"
            + " WHERE NOT EXISTS (SELECT 1 FROM accounts WHERE name_lower = ?)"
            + " AND (SELECT COUNT(*) FROM accounts WHERE registered_ip = ?) < ?;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, account.nameLower());
      stmt.setString(2, account.realName());
      stmt.setString(3, account.passwordHash());
      stmt.setLong(4, account.registeredAt());
      stmt.setString(5, account.registeredIp());
      if (account.uuid() != null) {
        stmt.setString(6, account.uuid());
      } else {
        stmt.setNull(6, Types.VARCHAR);
      }
      if (account.platform() != null) {
        stmt.setString(7, account.platform().name());
      } else {
        stmt.setNull(7, Types.VARCHAR);
      }
      stmt.setString(8, account.nameLower());
      stmt.setString(9, account.registeredIp());
      stmt.setInt(10, maxPerIp);
      int rows = stmt.executeUpdate();
      if (rows > 0) {
        return InsertOutcome.INSERTED;
      }
    } catch (SQLException e) {
      if (isDuplicateKey(e)) {
        return InsertOutcome.NAME_EXISTS;
      }
      throw new StorageException("Failed to insert limited account for " + account.nameLower(), e);
    }

    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt =
            conn.prepareStatement("SELECT 1 FROM accounts WHERE name_lower = ?;")) {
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
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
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
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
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
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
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
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      conn.setAutoCommit(false);
      try {
        for (AuditEvent event : events) {
          stmt.setLong(1, event.at());
          stmt.setString(2, event.type().name());
          stmt.setString(3, event.nameLower());
          stmt.setString(4, event.ip());
          stmt.setString(5, event.detail());
          stmt.addBatch();
        }
        stmt.executeBatch();
        conn.commit();
      } catch (SQLException e) {
        conn.rollback();
        throw new StorageException(
            "Failed to insert batch of " + events.size() + " audit events", e);
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to insert audit events", e);
    }
  }

  @Override
  public List<AuditEvent> findAuditLogsByName(String nameLower, int limit) {
    Objects.requireNonNull(nameLower, "nameLower cannot be null");
    int effectiveLimit = Math.max(1, Math.min(limit, 20));
    String sql =
        "SELECT at, event, name_lower, ip, detail FROM audit_log WHERE name_lower = ?"
            + " ORDER BY at DESC, id DESC LIMIT ?;";
    List<AuditEvent> list = new ArrayList<>();
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, nameLower);
      stmt.setInt(2, effectiveLimit);
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          long at = rs.getLong("at");
          AuditType type;
          try {
            type = AuditType.valueOf(rs.getString("event"));
          } catch (IllegalArgumentException e) {
            type = AuditType.LOGIN_FAILURE;
          }
          list.add(
              new AuditEvent(
                  at,
                  type,
                  rs.getString("name_lower"),
                  rs.getString("ip"),
                  rs.getString("detail")));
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
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, epochMillis);
      return stmt.executeUpdate();
    } catch (SQLException e) {
      throw new StorageException("Failed to purge audit log entries older than " + epochMillis, e);
    }
  }

  /** Returns the pool source, never null. */
  public ConnectionSource connectionSource() {
    return connectionSource;
  }

  @Override
  public void close() {
    if (closeable != null) {
      try {
        closeable.close();
      } catch (Exception e) {
        throw new StorageException("Failed to close MySQL resources", e);
      }
    }
  }
}
