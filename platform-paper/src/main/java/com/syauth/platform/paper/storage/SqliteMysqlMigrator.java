package com.syauth.platform.paper.storage;

import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.NewAccount;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.DatabaseConfig;
import com.syauth.core.storage.DatabaseFactory;
import com.syauth.core.storage.DatabaseType;
import com.syauth.core.storage.StorageHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Copies accounts and audit history from the local SQLite database into a MySQL/MariaDB database.
 *
 * <p>Strictly additive: the source file is opened read-only and is never modified, deleted, or
 * overwritten; conflicting rows in the target are skipped and reported, never replaced. Internal
 * database ids are not preserved (MySQL assigns new ids); identity UUIDs, password hashes,
 * registration timestamps, last login timestamps and IPs are preserved. Credentials never appear in
 * any log output.
 */
public final class SqliteMysqlMigrator {

  /** Migration summary; never contains credentials. */
  public record Result(
      int accountsCopied,
      int accountsSkipped,
      int auditRowsCopied,
      boolean auditSkippedBecauseTargetNotEmpty,
      boolean sourceMissing,
      String failureReason) {

    /** Returns whether the migration completed without an error. */
    public boolean success() {
      return failureReason == null;
    }
  }

  private SqliteMysqlMigrator() {}

  /**
   * Runs the migration.
   *
   * @param sqliteFile source SQLite database file
   * @param target configured MySQL database
   * @param logger logger for non-sensitive output
   * @return migration summary; never contains credentials
   */
  public static Result migrate(Path sqliteFile, DatabaseConfig target, Logger logger) {
    Objects.requireNonNull(sqliteFile, "sqliteFile cannot be null");
    Objects.requireNonNull(target, "target cannot be null");
    if (target.type() != DatabaseType.MYSQL) {
      return new Result(0, 0, 0, false, false, "target must be a MySQL configuration");
    }
    if (!Files.exists(sqliteFile)) {
      return new Result(0, 0, 0, false, true, "no SQLite database found at the source path");
    }

    int accountsCopied = 0;
    int accountsSkipped = 0;
    int auditRowsCopied = 0;
    boolean auditSkipped = false;
    StorageHandle targetHandle = null;
    Connection source = null;

    try {
      source =
          DriverManager.getConnection(
              "jdbc:sqlite:file:" + sqliteFile.toAbsolutePath() + "?mode=ro");
      targetHandle = DatabaseFactory.open(target, logger);
      AccountRepository targetRepo = targetHandle.accountRepository();

      try (Statement stmt = source.createStatement();
          ResultSet rs =
              stmt.executeQuery(
                  "SELECT name_lower, real_name, password_hash, registered_at, registered_ip,"
                      + " last_login_at, last_ip, uuid, platform FROM accounts;")) {
        while (rs.next()) {
          NewAccount account =
              new NewAccount(
                  rs.getString("name_lower"),
                  rs.getString("real_name"),
                  rs.getString("password_hash"),
                  rs.getLong("registered_at"),
                  rs.getString("registered_ip"),
                  rs.getString("uuid"),
                  toPlatform(rs.getString("platform")));
          if (targetRepo.insert(account)) {
            accountsCopied++;
          } else {
            accountsSkipped++;
          }
        }
      }

      // Audit history is copied only when the target has no audit rows yet, so re-running the
      // migration can never duplicate forensic records.
      boolean targetEmpty;
      try (Connection conn = targetHandle.connectionSource().getConnection();
          Statement stmt = conn.createStatement();
          ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM audit_log;")) {
        targetEmpty = rs.next() && rs.getLong(1) == 0;
      }
      if (targetEmpty) {
        auditRowsCopied = copyAudit(source, targetHandle);
      } else {
        auditSkipped = true;
      }

      logger.info(
          "SQLite -> MySQL migration finished: accounts copied="
              + accountsCopied
              + ", skipped (already present)="
              + accountsSkipped
              + ", audit rows copied="
              + auditRowsCopied
              + (auditSkipped ? ", audit copy skipped (target not empty)" : ""));
      return new Result(
          accountsCopied, accountsSkipped, auditRowsCopied, auditSkipped, false, null);
    } catch (Exception e) {
      String reason = "migration failed (" + e.getClass().getSimpleName() + ")";
      logger.warning(reason + "; the source database was not modified");
      return new Result(
          accountsCopied, accountsSkipped, auditRowsCopied, auditSkipped, false, reason);
    } finally {
      if (targetHandle != null) {
        try {
          targetHandle.close();
        } catch (Exception ignored) {
          // best-effort close
        }
      }
      if (source != null) {
        try {
          source.close();
        } catch (Exception ignored) {
          // best-effort close
        }
      }
    }
  }

  private static int copyAudit(Connection source, StorageHandle targetHandle) throws Exception {
    int copied = 0;
    try (Connection target = targetHandle.connectionSource().getConnection()) {
      target.setAutoCommit(false);
      try (PreparedStatement insert =
              target.prepareStatement(
                  "INSERT INTO audit_log (at, event, name_lower, ip, detail) VALUES (?, ?, ?, ?, ?)");
          Statement stmt = source.createStatement();
          ResultSet rs =
              stmt.executeQuery(
                  "SELECT at, event, name_lower, ip, detail FROM audit_log ORDER BY id;")) {
        while (rs.next()) {
          insert.setLong(1, rs.getLong("at"));
          insert.setString(2, rs.getString("event"));
          insert.setString(3, rs.getString("name_lower"));
          String ip = rs.getString("ip");
          if (ip != null) {
            insert.setString(4, ip);
          } else {
            insert.setNull(4, Types.VARCHAR);
          }
          insert.setString(5, rs.getString("detail"));
          insert.addBatch();
          copied++;
        }
        insert.executeBatch();
        target.commit();
      } catch (Exception e) {
        target.rollback();
        throw e;
      } finally {
        target.setAutoCommit(true);
      }
    }
    return copied;
  }

  private static AccountPlatform toPlatform(String value) {
    if (value == null) {
      return null;
    }
    try {
      return AccountPlatform.fromDb(value);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
