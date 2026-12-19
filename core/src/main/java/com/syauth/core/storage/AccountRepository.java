package com.syauth.core.storage;

import com.syauth.core.account.Account;
import com.syauth.core.account.NewAccount;
import java.util.Optional;

/**
 * Blocking repository for persistent account storage.
 *
 * <p>All methods in this interface are blocking and must be called only from the dedicated storage
 * executor thread. They must never be invoked on the server main thread.
 */
public interface AccountRepository extends AutoCloseable {

  /**
   * Looks up an account by its normalized lower-cased username.
   *
   * @param nameLower normalized username
   * @return account if found, or empty
   */
  Optional<Account> findByNameLower(String nameLower);

  /**
   * Looks up an account by its platform identity UUID.
   *
   * @param uuid platform identity UUID (for Bedrock accounts, the Floodgate UUID)
   * @return account if found, or empty
   */
  Optional<Account> findByUuid(String uuid);

  /** Outcome of an account insertion attempt when subject to per-IP limits. */
  enum InsertOutcome {
    INSERTED,
    NAME_EXISTS,
    IP_LIMIT
  }

  /**
   * Inserts a new account.
   *
   * @param account account to insert
   * @return true if inserted, false if nameLower already exists
   */
  boolean insert(NewAccount account);

  /**
   * Inserts a new account atomically subject to a maximum accounts per IP limit.
   *
   * @param account account to insert
   * @param maxPerIp maximum accounts allowed from account.registeredIp() (<= 0 means unlimited)
   * @return outcome of the insertion attempt
   */
  default InsertOutcome insertLimited(NewAccount account, int maxPerIp) {
    return insert(account) ? InsertOutcome.INSERTED : InsertOutcome.NAME_EXISTS;
  }

  /**
   * Updates an existing account's password hash.
   *
   * @param nameLower normalized username
   * @param phcHash new PHC password hash
   * @return true if an account row was updated, false if not found
   */
  boolean updatePasswordHash(String nameLower, String phcHash);

  /**
   * Records a successful login timestamp and IP address.
   *
   * @param nameLower normalized username
   * @param atMillis epoch timestamp in milliseconds
   * @param ip client IP address, or null if IP storing is disabled
   */
  void recordLogin(String nameLower, long atMillis, String ip);

  /**
   * Deletes an account by its normalized username.
   *
   * @param nameLower normalized username
   * @return true if an account was deleted, false if not found
   */
  boolean delete(String nameLower);

  /**
   * Persists a batch of audit events atomically in one transaction.
   *
   * @param events list of audit events to insert
   */
  default void insertAuditEvents(java.util.List<com.syauth.core.audit.AuditEvent> events) {}

  /**
   * Queries the latest audit log entries for an account, ordered newest first.
   *
   * @param nameLower normalized username
   * @param limit maximum entries to retrieve
   * @return list of audit log events
   */
  default java.util.List<com.syauth.core.audit.AuditEvent> findAuditLogsByName(
      String nameLower, int limit) {
    return java.util.List.of();
  }

  /**
   * Deletes audit log entries with timestamps strictly older than the given cutoff.
   *
   * @param epochMillis cutoff timestamp in milliseconds
   * @return number of purged entries
   */
  default int purgeAuditLogsOlderThan(long epochMillis) {
    return 0;
  }

  /** Closes the underlying database connection and releases resources. */
  @Override
  void close();
}
