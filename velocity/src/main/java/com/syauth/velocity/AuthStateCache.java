package com.syauth.velocity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory proxy authentication cache. The shared database remains authoritative: entries are only
 * refreshed by database checks or signed messages, never trusted by third parties.
 */
public final class AuthStateCache {

  /** Cached authentication state for a player identity. */
  public enum State {
    /** No result yet for this connection. */
    UNKNOWN,
    /** The database reports no valid session. */
    UNAUTHENTICATED,
    /** The database reports a valid session. */
    AUTHENTICATED,
    /** Session validation failed (database problem). */
    VALIDATION_FAILED
  }

  /** One cache entry. */
  public record Entry(State state, long expiresAt, long checkedAt) {}

  private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

  /**
   * Stores a state update.
   *
   * @param uuid player identity
   * @param state new state
   * @param expiresAt session expiry (0 when unknown/none)
   * @param checkedAt when the check happened
   */
  public void put(UUID uuid, State state, long expiresAt, long checkedAt) {
    entries.put(uuid, new Entry(state, expiresAt, checkedAt));
  }

  /**
   * Removes a connection entry.
   *
   * @param uuid player identity
   */
  public void remove(UUID uuid) {
    entries.remove(uuid);
  }

  /**
   * Returns the cached entry.
   *
   * @param uuid player identity
   * @return entry or {@link Entry} in {@link State#UNKNOWN}
   */
  public Entry get(UUID uuid) {
    return entries.getOrDefault(uuid, new Entry(State.UNKNOWN, 0L, 0L));
  }

  /**
   * Returns whether the player is known to be authenticated right now.
   *
   * @param uuid player identity
   * @return true only when the database reported a valid session
   */
  public boolean isAuthenticated(UUID uuid) {
    Entry entry = entries.get(uuid);
    if (entry == null || entry.state() != State.AUTHENTICATED) {
      return false;
    }
    return entry.expiresAt() <= 0 || entry.expiresAt() > System.currentTimeMillis();
  }

  /** Returns the number of tracked connections. */
  public int size() {
    return entries.size();
  }
}
