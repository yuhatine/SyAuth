package com.syauth.core.storage;

import com.syauth.core.auth.SessionRecord;
import com.syauth.core.auth.SessionRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC implementation of {@link SessionRepository} working on both SQLite and MySQL/MariaDB.
 *
 * <p>The SQL is deliberately portable (SELECT/UPDATE/INSERT/DELETE only, no dialect-specific upsert
 * syntax): the one-row-per-player invariant is enforced by first updating the existing row and
 * falling back to an insert, retrying the update when a concurrent writer wins the race. Schema DDL
 * is dialect-specific but idempotent.
 */
public final class JdbcSessionRepository implements SessionRepository {

  private final ConnectionSource connectionSource;
  private final DatabaseType type;

  public JdbcSessionRepository(ConnectionSource connectionSource, DatabaseType type) {
    this.connectionSource = Objects.requireNonNull(connectionSource, "connectionSource");
    this.type = Objects.requireNonNull(type, "type cannot be null");
    ensureSchema();
  }

  private void ensureSchema() {
    String createTable;
    String[] indexes;
    if (type == DatabaseType.MYSQL) {
      createTable =
          """
          CREATE TABLE IF NOT EXISTS syauth_sessions (
            id                BIGINT AUTO_INCREMENT PRIMARY KEY,
            account_id        BIGINT       NOT NULL,
            player_uuid       VARCHAR(64)  NOT NULL,
            session_token_hash VARCHAR(128) NOT NULL,
            created_at        BIGINT       NOT NULL,
            expires_at        BIGINT       NOT NULL,
            last_activity     BIGINT       NOT NULL,
            revoked           TINYINT      NOT NULL DEFAULT 0,
            bound_ip          VARCHAR(64)  NULL,
            UNIQUE KEY uq_sessions_player_uuid (player_uuid),
            KEY idx_sessions_account (account_id),
            KEY idx_sessions_expires (expires_at)
          ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
          """;
      indexes = new String[] {};
    } else {
      createTable =
          """
          CREATE TABLE IF NOT EXISTS syauth_sessions (
            id                 INTEGER PRIMARY KEY AUTOINCREMENT,
            account_id         INTEGER NOT NULL,
            player_uuid        TEXT    NOT NULL,
            session_token_hash TEXT    NOT NULL,
            created_at         INTEGER NOT NULL,
            expires_at         INTEGER NOT NULL,
            last_activity      INTEGER NOT NULL,
            revoked            INTEGER NOT NULL DEFAULT 0,
            bound_ip           TEXT,
            UNIQUE(player_uuid)
          );
          """;
      indexes =
          new String[] {
            "CREATE INDEX IF NOT EXISTS idx_sessions_account ON syauth_sessions(account_id);",
            "CREATE INDEX IF NOT EXISTS idx_sessions_expires ON syauth_sessions(expires_at);"
          };
    }

    try (Connection conn = connectionSource.getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.execute(createTable);
      for (String index : indexes) {
        stmt.execute(index);
      }
      ensureColumn(conn, type);
    } catch (SQLException e) {
      throw new StorageException("Failed to initialize session schema", e);
    }
  }

  /**
   * Adds the {@code bound_ip} column to session tables created by earlier SyAuth builds. {@code
   * CREATE TABLE IF NOT EXISTS} cannot add columns to an existing table, so the ALTER is applied
   * conditionally and tolerated when the column already exists.
   */
  private void ensureColumn(Connection conn, DatabaseType type) throws SQLException {
    boolean exists = false;
    try (Statement stmt = conn.createStatement()) {
      if (type == DatabaseType.MYSQL) {
        try (ResultSet rs =
            stmt.executeQuery(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()"
                    + " AND table_name = 'syauth_sessions' AND column_name = 'bound_ip'")) {
          exists = rs.next() && rs.getLong(1) > 0;
        }
      } else {
        try (ResultSet rs = stmt.executeQuery("PRAGMA table_info(syauth_sessions);")) {
          while (rs.next()) {
            if ("bound_ip".equalsIgnoreCase(rs.getString("name"))) {
              exists = true;
              break;
            }
          }
        }
      }
      if (!exists) {
        stmt.execute(
            type == DatabaseType.MYSQL
                ? "ALTER TABLE syauth_sessions ADD COLUMN bound_ip VARCHAR(64) NULL;"
                : "ALTER TABLE syauth_sessions ADD COLUMN bound_ip TEXT;");
      }
    }
  }

  @Override
  public Optional<SessionRecord> findValid(UUID playerUuid, long nowMillis) {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
    String sql =
        "SELECT account_id, player_uuid, created_at, expires_at, last_activity, revoked, bound_ip"
            + " FROM syauth_sessions WHERE player_uuid = ? AND revoked = 0 AND expires_at > ?;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, playerUuid.toString());
      stmt.setLong(2, nowMillis);
      try (ResultSet rs = stmt.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(readRecord(rs));
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to look up session for player identity", e);
    }
  }

  private SessionRecord readRecord(ResultSet rs) throws SQLException {
    return new SessionRecord(
        rs.getLong("account_id"),
        UUID.fromString(rs.getString("player_uuid")),
        rs.getLong("created_at"),
        rs.getLong("expires_at"),
        rs.getLong("last_activity"),
        rs.getInt("revoked") != 0,
        rs.getString("bound_ip"));
  }

  @Override
  public void upsertSession(
      long accountId, UUID playerUuid, String tokenHash, long nowMillis, long expiresAtMillis) {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
    Objects.requireNonNull(tokenHash, "tokenHash cannot be null");

    String updateSql =
        "UPDATE syauth_sessions SET account_id = ?, session_token_hash = ?, created_at = ?,"
            + " expires_at = ?, last_activity = ?, revoked = 0 WHERE player_uuid = ?;";
    try (Connection conn = connectionSource.getConnection()) {
      if (runUpdate(
              conn,
              updateSql,
              accountId,
              tokenHash,
              nowMillis,
              expiresAtMillis,
              nowMillis,
              playerUuid)
          > 0) {
        return;
      }
      String insertSql =
          "INSERT INTO syauth_sessions (account_id, player_uuid, session_token_hash, created_at,"
              + " expires_at, last_activity, revoked) VALUES (?, ?, ?, ?, ?, ?, 0);";
      try (PreparedStatement stmt = conn.prepareStatement(insertSql)) {
        stmt.setLong(1, accountId);
        stmt.setString(2, playerUuid.toString());
        stmt.setString(3, tokenHash);
        stmt.setLong(4, nowMillis);
        stmt.setLong(5, expiresAtMillis);
        stmt.setLong(6, nowMillis);
        stmt.executeUpdate();
      } catch (SQLException insertError) {
        // A concurrent writer inserted the row first; re-apply the update.
        if (runUpdate(
                conn,
                updateSql,
                accountId,
                tokenHash,
                nowMillis,
                expiresAtMillis,
                nowMillis,
                playerUuid)
            <= 0) {
          throw new StorageException("Failed to store session for player identity", insertError);
        }
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to store session for player identity", e);
    }
  }

  private int runUpdate(
      Connection conn,
      String sql,
      long accountId,
      String tokenHash,
      long createdAt,
      long expiresAt,
      long lastActivity,
      UUID playerUuid)
      throws SQLException {
    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, accountId);
      stmt.setString(2, tokenHash);
      stmt.setLong(3, createdAt);
      stmt.setLong(4, expiresAt);
      stmt.setLong(5, lastActivity);
      stmt.setString(6, playerUuid.toString());
      return stmt.executeUpdate();
    }
  }

  @Override
  public Optional<SessionRecord> findLatest(UUID playerUuid) {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
    String sql =
        "SELECT account_id, player_uuid, created_at, expires_at, last_activity, revoked, bound_ip"
            + " FROM syauth_sessions WHERE player_uuid = ? ORDER BY created_at DESC, id DESC";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, playerUuid.toString());
      try (ResultSet rs = stmt.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(readRecord(rs));
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to look up session history for player identity", e);
    }
  }

  @Override
  public Optional<SessionRecord> findLatestByAccount(long accountId) {
    String sql =
        "SELECT account_id, player_uuid, created_at, expires_at, last_activity, revoked, bound_ip"
            + " FROM syauth_sessions WHERE account_id = ? ORDER BY created_at DESC, id DESC";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, accountId);
      try (ResultSet rs = stmt.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(readRecord(rs));
      }
    } catch (SQLException e) {
      throw new StorageException("Failed to look up session history for account", e);
    }
  }

  @Override
  public boolean touch(UUID playerUuid, long nowMillis, Long newExpiresAtMillis) {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
    if (newExpiresAtMillis == null) {
      String sql =
          "UPDATE syauth_sessions SET last_activity = ? WHERE player_uuid = ? AND revoked = 0"
              + " AND expires_at > ?;";
      try (Connection conn = connectionSource.getConnection();
          PreparedStatement stmt = conn.prepareStatement(sql)) {
        stmt.setLong(1, nowMillis);
        stmt.setString(2, playerUuid.toString());
        stmt.setLong(3, nowMillis);
        return stmt.executeUpdate() > 0;
      } catch (SQLException e) {
        throw new StorageException("Failed to record session activity", e);
      }
    }
    String sql =
        "UPDATE syauth_sessions SET last_activity = ?, expires_at = ? WHERE player_uuid = ?"
            + " AND revoked = 0 AND expires_at > ?;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, nowMillis);
      stmt.setLong(2, newExpiresAtMillis);
      stmt.setString(3, playerUuid.toString());
      stmt.setLong(4, nowMillis);
      return stmt.executeUpdate() > 0;
    } catch (SQLException e) {
      throw new StorageException("Failed to record session activity", e);
    }
  }

  @Override
  public boolean revokeByUuid(UUID playerUuid, long nowMillis) {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
    String sql =
        "UPDATE syauth_sessions SET revoked = 1, last_activity = ? WHERE player_uuid = ?"
            + " AND revoked = 0;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, nowMillis);
      stmt.setString(2, playerUuid.toString());
      return stmt.executeUpdate() > 0;
    } catch (SQLException e) {
      throw new StorageException("Failed to revoke session", e);
    }
  }

  @Override
  public int revokeByAccount(long accountId, long nowMillis) {
    String sql =
        "UPDATE syauth_sessions SET revoked = 1, last_activity = ? WHERE account_id = ?"
            + " AND revoked = 0;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, nowMillis);
      stmt.setLong(2, accountId);
      return stmt.executeUpdate();
    } catch (SQLException e) {
      throw new StorageException("Failed to revoke sessions for account", e);
    }
  }

  @Override
  public int deleteExpiredBefore(long cutoffMillis) {
    String sql = "DELETE FROM syauth_sessions WHERE expires_at < ?;";
    try (Connection conn = connectionSource.getConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, cutoffMillis);
      return stmt.executeUpdate();
    } catch (SQLException e) {
      throw new StorageException("Failed to purge expired sessions", e);
    }
  }
}
