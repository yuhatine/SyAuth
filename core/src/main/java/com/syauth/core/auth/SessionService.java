package com.syauth.core.auth;

import com.syauth.core.storage.StorageExecutor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Centralized cross-server authentication sessions.
 *
 * <p>Sessions are stored in the shared database so that a login on one server is visible to every
 * server and to the proxy. Tokens are 32 bytes of {@link SecureRandom} output, base64url-encoded
 * for transport and stored **only** as SHA-256 hashes. Expiration is enforced server-side against
 * the injected {@link Clock}; a plaintext token is never persisted, logged, or returned twice.
 */
public final class SessionService {

  private final SessionRepository repository;
  private final StorageExecutor storageExecutor;
  private final Clock clock;
  private final Logger logger;
  private final SecureRandom random = new SecureRandom();

  /** Issued session handed to the creator exactly once. */
  public record Issued(SessionRecord session, String token) {}

  public SessionService(
      SessionRepository repository, StorageExecutor storageExecutor, Clock clock, Logger logger) {
    this.repository = Objects.requireNonNull(repository, "repository cannot be null");
    this.storageExecutor =
        Objects.requireNonNull(storageExecutor, "storageExecutor cannot be null");
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.logger = Objects.requireNonNull(logger, "logger cannot be null");
  }

  /**
   * Looks up the active session for a player identity.
   *
   * @param playerUuid player identity UUID
   * @return future with the active session, or empty
   */
  public CompletableFuture<Optional<SessionRecord>> findValid(UUID playerUuid) {
    if (playerUuid == null) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    long now = clock.millis();
    return storageExecutor
        .submit(() -> repository.findValid(playerUuid, now))
        .exceptionally(ex -> Optional.empty());
  }

  /**
   * Creates (or atomically replaces) the session for a player identity without binding an IP.
   *
   * @param accountId internal account id
   * @param playerUuid player identity UUID
   * @param ttl session lifetime
   * @return future with the issued record and the one-time plaintext token
   */
  public CompletableFuture<Issued> create(long accountId, UUID playerUuid, Duration ttl) {
    return create(accountId, playerUuid, ttl, null);
  }

  /**
   * Creates (or atomically replaces) the session for a player identity. Replacing invalidates the
   * previous token because only its hash is stored.
   *
   * @param accountId internal account id
   * @param playerUuid player identity UUID
   * @param ttl session lifetime
   * @param boundIp client IP to bind the session to, or null
   * @return future with the issued record and the one-time plaintext token
   */
  public CompletableFuture<Issued> create(
      long accountId, UUID playerUuid, Duration ttl, String boundIp) {
    Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
    Objects.requireNonNull(ttl, "ttl cannot be null");
    if (ttl.isNegative() || ttl.isZero()) {
      throw new IllegalArgumentException("ttl must be positive");
    }
    long now = clock.millis();
    long expiresAt = now + ttl.toMillis();
    String token = generateToken();
    String tokenHash = hashToken(token);
    return storageExecutor
        .submit(
            () -> {
              repository.upsertSession(accountId, playerUuid, tokenHash, now, expiresAt);
              return new Issued(
                  new SessionRecord(accountId, playerUuid, now, expiresAt, now, false), token);
            })
        .exceptionally(
            ex -> {
              logger.log(Level.WARNING, "Failed to create session for player identity", ex);
              return null;
            });
  }

  /**
   * Looks up the newest session for a player identity regardless of revocation or expiry.
   *
   * @param playerUuid player identity UUID
   * @return future with the newest session, or empty
   */
  public CompletableFuture<Optional<SessionRecord>> findLatest(UUID playerUuid) {
    if (playerUuid == null) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    return storageExecutor
        .submit(() -> repository.findLatest(playerUuid))
        .exceptionally(ex -> Optional.empty());
  }

  /**
   * Looks up the newest session belonging to an account regardless of revocation or expiry.
   *
   * @param accountId internal account id
   * @return future with the newest session, or empty
   */
  public CompletableFuture<Optional<SessionRecord>> findLatestByAccount(long accountId) {
    return storageExecutor
        .submit(() -> repository.findLatestByAccount(accountId))
        .exceptionally(ex -> Optional.empty());
  }

  /**
   * Records activity for an active session, optionally sliding its expiration.
   *
   * @param playerUuid player identity UUID
   * @param refreshExpiration whether to slide the expiration forward by {@code duration}
   * @param duration sliding window when refreshing
   * @return future completing with true when an active session was touched
   */
  public CompletableFuture<Boolean> touch(
      UUID playerUuid, boolean refreshExpiration, Duration duration) {
    if (playerUuid == null) {
      return CompletableFuture.completedFuture(false);
    }
    long now = clock.millis();
    Long newExpiry =
        refreshExpiration && duration != null && !duration.isNegative()
            ? now + duration.toMillis()
            : null;
    return storageExecutor
        .submit(() -> repository.touch(playerUuid, now, newExpiry))
        .exceptionally(ex -> false);
  }

  /**
   * Revokes the active session for a player identity.
   *
   * @param playerUuid player identity UUID
   * @return future completing with true when a session was revoked
   */
  public CompletableFuture<Boolean> revoke(UUID playerUuid) {
    if (playerUuid == null) {
      return CompletableFuture.completedFuture(false);
    }
    long now = clock.millis();
    return storageExecutor
        .submit(() -> repository.revokeByUuid(playerUuid, now))
        .exceptionally(ex -> false);
  }

  /**
   * Revokes every active session of an account (used on password change and admin revocation).
   *
   * @param accountId internal account id
   * @return future with the number of revoked sessions
   */
  public CompletableFuture<Integer> revokeAllForAccount(long accountId) {
    long now = clock.millis();
    return storageExecutor
        .submit(() -> repository.revokeByAccount(accountId, now))
        .exceptionally(ex -> 0);
  }

  /**
   * Deletes sessions that expired more than the retention window ago.
   *
   * @param retention how long expired sessions are kept for diagnostics
   * @return future with the number of deleted rows
   */
  public CompletableFuture<Integer> purgeExpired(Duration retention) {
    long cutoff = clock.millis() - Math.max(0L, retention.toMillis());
    return storageExecutor
        .submit(() -> repository.deleteExpiredBefore(cutoff))
        .exceptionally(ex -> 0);
  }

  /** Returns the configured repository (for migration/admin tooling). */
  public SessionRepository repository() {
    return repository;
  }

  /**
   * Generates a cryptographically secure 32-byte session token, base64url-encoded.
   *
   * @return the token (caller must not log it)
   */
  public static String generateToken() {
    byte[] raw = new byte[32];
    new SecureRandom().nextBytes(raw);
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
  }

  /**
   * Hashes a session token with SHA-256 for storage.
   *
   * @param token plaintext token
   * @return lowercase hex digest
   */
  public static String hashToken(String token) {
    Objects.requireNonNull(token, "token cannot be null");
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }
}
