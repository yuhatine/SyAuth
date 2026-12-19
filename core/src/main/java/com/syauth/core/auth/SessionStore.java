package com.swiftlogin.core.auth;

import com.swiftlogin.core.account.NameNormalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * In-memory store for player auto-login sessions bound strictly to the player name key and IP key.
 */
public final class SessionStore {

  public static final int MAX_ENTRIES = 50_000;

  private final Clock clock;
  private final ConcurrentMap<String, SessionEntry> sessions = new ConcurrentHashMap<>();

  public SessionStore(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
  }

  private record SessionEntry(String ipKey, Instant expiresAt) {}

  /**
   * Stores an auto-login session for the given player name and IP key with the specified timeout.
   * If the store reaches capacity, expired entries are purged first. If still full, the session is
   * dropped.
   *
   * @param nameKey normalized player name or raw name to normalize
   * @param ipKey usable IP key from IP policy
   * @param timeout validity duration counted from quit
   */
  public void remember(String nameKey, String ipKey, Duration timeout) {
    if (nameKey == null
        || ipKey == null
        || timeout == null
        || timeout.isNegative()
        || timeout.isZero()) {
      return;
    }
    String normalizedName = NameNormalizer.toKey(nameKey);
    Instant expiresAt = clock.instant().plus(timeout);

    if (sessions.size() >= MAX_ENTRIES) {
      purgeExpired();
      if (sessions.size() >= MAX_ENTRIES && !sessions.containsKey(normalizedName)) {
        return;
      }
    }

    sessions.put(normalizedName, new SessionEntry(ipKey, expiresAt));
  }

  /**
   * Attempts to restore a session for the player.
   *
   * @param nameKey player name or name key
   * @param ipKey current connecting IP key
   * @return true if valid session exists and IP key matches; does not consume the session
   */
  public boolean tryRestore(String nameKey, String ipKey) {
    if (nameKey == null || ipKey == null) {
      return false;
    }
    String normalizedName = NameNormalizer.toKey(nameKey);
    SessionEntry entry = sessions.get(normalizedName);
    if (entry == null) {
      return false;
    }

    if (!clock.instant().isBefore(entry.expiresAt())) {
      sessions.remove(normalizedName, entry);
      return false;
    }

    return Objects.equals(entry.ipKey(), ipKey);
  }

  /**
   * Invalidates any active session for the given player.
   *
   * @param nameKey player name or name key
   */
  public void invalidate(String nameKey) {
    if (nameKey != null) {
      sessions.remove(NameNormalizer.toKey(nameKey));
    }
  }

  /** Purges all expired sessions from memory. */
  public void purgeExpired() {
    Instant now = clock.instant();
    sessions.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
  }

  /** Returns current count of sessions in memory. */
  public int size() {
    return sessions.size();
  }
}
