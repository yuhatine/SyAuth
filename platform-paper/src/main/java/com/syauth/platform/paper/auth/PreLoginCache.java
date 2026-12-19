package com.syauth.platform.paper.auth;

import com.syauth.core.auth.SessionRecord;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Short-lived in-memory cache holding registration check results from async pre-login so the
 * synchronous player join event can initialize authentication state.
 */
public final class PreLoginCache {

  private static final long TTL_SECONDS = 30L;

  private final ConcurrentHashMap<UUID, PreLoginSession> cache = new ConcurrentHashMap<>();
  private final Clock clock;

  public record PreLoginSession(
      UUID uuid,
      String name,
      boolean registered,
      Optional<String> lastIp,
      boolean challengeRequired,
      Instant expiresAt,
      Optional<SessionRecord> networkSession) {

    public PreLoginSession {
      Objects.requireNonNull(uuid, "uuid cannot be null");
      Objects.requireNonNull(name, "name cannot be null");
      Objects.requireNonNull(lastIp, "lastIp cannot be null");
      Objects.requireNonNull(expiresAt, "expiresAt cannot be null");
      Objects.requireNonNull(networkSession, "networkSession cannot be null");
    }

    public PreLoginSession(UUID uuid, String name, boolean registered, Instant expiresAt) {
      this(uuid, name, registered, Optional.empty(), false, expiresAt, Optional.empty());
    }

    /** Returns whether the pre-login check found a valid centralized session. */
    public boolean networkSessionValid() {
      return networkSession.isPresent();
    }
  }

  public PreLoginCache(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
  }

  /**
   * Stores an account registration check result for a player connection.
   *
   * @param uuid connection UUID
   * @param name player username
   * @param registered whether an account exists in the repository
   */
  public void put(UUID uuid, String name, boolean registered) {
    put(uuid, name, registered, Optional.empty(), false);
  }

  /**
   * Stores an account registration check result and anti-bot challenge requirement.
   *
   * @param uuid connection UUID
   * @param name player username
   * @param registered whether an account exists in the repository
   * @param lastIp stored last IP if registered
   * @param challengeRequired whether a captcha challenge must be presented
   */
  public void put(
      UUID uuid,
      String name,
      boolean registered,
      Optional<String> lastIp,
      boolean challengeRequired) {
    put(uuid, name, registered, lastIp, challengeRequired, Optional.empty());
  }

  /**
   * Stores an account registration check result, challenge requirement and centralized session.
   *
   * @param uuid connection UUID
   * @param name player username
   * @param registered whether an account exists in the repository
   * @param lastIp stored last IP if registered
   * @param challengeRequired whether a captcha challenge must be presented
   * @param networkSession valid centralized session found for the player identity, or empty
   */
  public void put(
      UUID uuid,
      String name,
      boolean registered,
      Optional<String> lastIp,
      boolean challengeRequired,
      Optional<SessionRecord> networkSession) {
    Objects.requireNonNull(uuid, "uuid cannot be null");
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(lastIp, "lastIp cannot be null");
    cleanUp();
    Instant expiresAt = clock.instant().plusSeconds(TTL_SECONDS);
    cache.put(
        uuid,
        new PreLoginSession(
            uuid,
            name,
            registered,
            lastIp,
            challengeRequired,
            expiresAt,
            networkSession == null ? Optional.empty() : networkSession));
  }

  /**
   * Retrieves and removes the pre-login session for the given connection UUID.
   *
   * @param uuid connection UUID
   * @return optional containing the active session, or empty if missing/expired
   */
  public Optional<PreLoginSession> consume(UUID uuid) {
    if (uuid == null) {
      return Optional.empty();
    }
    PreLoginSession session = cache.remove(uuid);
    if (session == null) {
      return Optional.empty();
    }
    if (clock.instant().isAfter(session.expiresAt())) {
      return Optional.empty();
    }
    return Optional.of(session);
  }

  /**
   * Retrieves without removing the pre-login session for the given connection UUID.
   *
   * @param uuid connection UUID
   * @return optional containing the active session, or empty if missing/expired
   */
  public Optional<PreLoginSession> get(UUID uuid) {
    if (uuid == null) {
      return Optional.empty();
    }
    PreLoginSession session = cache.get(uuid);
    if (session == null) {
      return Optional.empty();
    }
    if (clock.instant().isAfter(session.expiresAt())) {
      cache.remove(uuid, session);
      return Optional.empty();
    }
    return Optional.of(session);
  }

  /**
   * Invalidates a cache entry for a connection.
   *
   * @param uuid connection UUID
   */
  public void invalidate(UUID uuid) {
    if (uuid != null) {
      cache.remove(uuid);
    }
  }

  /** Removes all expired pre-login sessions. */
  public void cleanUp() {
    Instant now = clock.instant();
    cache.values().removeIf(session -> now.isAfter(session.expiresAt()));
  }

  /** Clears the entire cache. */
  public void clear() {
    cache.clear();
  }

  public int size() {
    return cache.size();
  }
}
