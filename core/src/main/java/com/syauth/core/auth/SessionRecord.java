package com.syauth.core.auth;

import java.util.Objects;
import java.util.UUID;

/**
 * Persisted cross-server authentication session.
 *
 * @param accountId internal account id the session belongs to
 * @param playerUuid stable player identity the session is bound to
 * @param createdAt creation timestamp in epoch milliseconds
 * @param expiresAt expiration timestamp in epoch milliseconds
 * @param lastActivity last validation/activity timestamp in epoch milliseconds
 * @param revoked whether the session has been explicitly revoked
 */
public record SessionRecord(
    long accountId,
    UUID playerUuid,
    long createdAt,
    long expiresAt,
    long lastActivity,
    boolean revoked) {

  public SessionRecord {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
  }

  /**
   * Returns whether this session is usable at the given instant.
   *
   * @param nowMillis current epoch milliseconds
   * @return true when not revoked and not expired
   */
  public boolean isValidAt(long nowMillis) {
    return !revoked && expiresAt > nowMillis;
  }
}
