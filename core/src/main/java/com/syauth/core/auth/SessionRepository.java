package com.syauth.core.auth;

import java.util.Optional;
import java.util.UUID;

/**
 * Blocking repository for centralized authentication sessions.
 *
 * <p>Implementations must only be called from the dedicated storage executor thread. Only token
 * hashes are ever persisted; plaintext session tokens never touch the database.
 */
public interface SessionRepository extends AutoCloseable {

  /**
   * Finds the active (not revoked, not expired) session for a player identity.
   *
   * @param playerUuid player identity UUID
   * @param nowMillis current epoch milliseconds
   * @return active session, or empty
   */
  Optional<SessionRecord> findValid(UUID playerUuid, long nowMillis);

  /**
   * Finds the newest session for a player identity regardless of revocation or expiry.
   *
   * @param playerUuid player identity UUID
   * @return newest session row, or empty
   */
  Optional<SessionRecord> findLatest(UUID playerUuid);

  /**
   * Finds the newest session belonging to an account regardless of revocation or expiry.
   *
   * @param accountId internal account id
   * @return newest session row, or empty
   */
  Optional<SessionRecord> findLatestByAccount(long accountId);

  /**
   * Creates or replaces the session for a player identity.
   *
   * @param accountId internal account id
   * @param playerUuid player identity UUID
   * @param tokenHash SHA-256 hex hash of the session token
   * @param nowMillis current epoch milliseconds
   * @param expiresAtMillis expiration timestamp in epoch milliseconds
   */
  void upsertSession(
      long accountId, UUID playerUuid, String tokenHash, long nowMillis, long expiresAtMillis);

  /**
   * Records activity for an active session, optionally sliding its expiration.
   *
   * @param playerUuid player identity UUID
   * @param nowMillis current epoch milliseconds
   * @param newExpiresAtMillis new expiration timestamp, or null to keep the current one
   * @return true when an active session row was updated
   */
  boolean touch(UUID playerUuid, long nowMillis, Long newExpiresAtMillis);

  /**
   * Revokes the session for a player identity.
   *
   * @param playerUuid player identity UUID
   * @param nowMillis current epoch milliseconds
   * @return true when an active session was revoked
   */
  boolean revokeByUuid(UUID playerUuid, long nowMillis);

  /**
   * Revokes every active session belonging to an account.
   *
   * @param accountId internal account id
   * @param nowMillis current epoch milliseconds
   * @return number of revoked sessions
   */
  int revokeByAccount(long accountId, long nowMillis);

  /**
   * Deletes sessions that expired before the given cutoff.
   *
   * @param cutoffMillis sessions with {@code expires_at < cutoffMillis} are deleted
   * @return number of deleted rows
   */
  int deleteExpiredBefore(long cutoffMillis);

  /** Releases any resources owned by the repository. */
  default void close() {}
}
