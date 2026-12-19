package com.swiftlogin.platform.paper.auth;

import com.swiftlogin.core.account.NameNormalizer;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Tracks consecutive failed authentication attempts per player name key. */
public final class FailedAttemptTracker {

  private final ConcurrentHashMap<String, AtomicInteger> attempts = new ConcurrentHashMap<>();

  /**
   * Increments and returns the failed attempt count for a player name key.
   *
   * @param name player username
   * @return new count of failed attempts
   */
  public int incrementAndGet(String name) {
    Objects.requireNonNull(name, "name cannot be null");
    String key = NameNormalizer.toKey(name);
    return attempts.computeIfAbsent(key, k -> new AtomicInteger(0)).incrementAndGet();
  }

  /**
   * Retrieves the current failed attempt count for a player.
   *
   * @param name player username
   * @return count of failed attempts, or 0 if none recorded
   */
  public int get(String name) {
    if (name == null) {
      return 0;
    }
    String key = NameNormalizer.toKey(name);
    AtomicInteger count = attempts.get(key);
    return count != null ? count.get() : 0;
  }

  /**
   * Resets the failed attempt count for a player.
   *
   * @param name player username
   */
  public void reset(String name) {
    if (name != null) {
      attempts.remove(NameNormalizer.toKey(name));
    }
  }

  /** Clears all recorded failed attempts. */
  public void clear() {
    attempts.clear();
  }
}
