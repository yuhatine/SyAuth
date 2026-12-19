package com.syauth.platform.paper.auth;

import com.syauth.api.event.AuthMethod;
import com.syauth.api.event.PlayerServerSwitchEvent;
import com.syauth.api.event.PlayerSessionCreatedEvent;
import com.syauth.api.event.PlayerSessionExpiredEvent;
import com.syauth.api.event.PlayerSessionRevokedEvent;
import com.syauth.api.event.PlayerUnauthenticatedEvent;
import com.syauth.core.account.Account;
import com.syauth.core.account.AccountService;
import com.syauth.core.audit.AuditService;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.auth.SessionRecord;
import com.syauth.core.auth.SessionService;
import com.syauth.core.net.IpPolicy;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Centralized cross-server authentication sessions on the Paper side.
 *
 * <p>On authentication a session row is created in the shared database; the session survives server
 * switches and quits until it expires or is revoked. Join-time validation happens on the pre-login
 * thread (async), results are applied on the main thread, and online players are periodically
 * revalidated so an expired/revoked session never keeps a player authenticated through local memory
 * alone.
 */
public final class NetworkSessionManager {

  private final SessionService sessions;
  private final AccountService accountService;
  private final Supplier<SyAuthConfig> configSupplier;
  private final PlayerAuthCoordinator coordinator;
  private final SchedulerAdapter scheduler;
  private final Plugin plugin;
  private final Clock clock;
  private final AuthStateRegistry authStateRegistry;
  private final AuditService auditService;
  private final Logger logger;

  /** Local expiry cache (optimistic); authoritative state is always the shared database. */
  private final Map<UUID, Long> expiryCache = new ConcurrentHashMap<>();

  private volatile NetworkMessageBridge messageBridge;

  public NetworkSessionManager(
      SessionService sessions,
      AccountService accountService,
      Supplier<SyAuthConfig> configSupplier,
      PlayerAuthCoordinator coordinator,
      SchedulerAdapter scheduler,
      Plugin plugin,
      Clock clock,
      AuthStateRegistry authStateRegistry,
      AuditService auditService,
      Logger logger) {
    this.sessions = Objects.requireNonNull(sessions, "sessions cannot be null");
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.scheduler = Objects.requireNonNull(scheduler, "scheduler cannot be null");
    this.plugin = Objects.requireNonNull(plugin, "plugin cannot be null");
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.authStateRegistry = Objects.requireNonNull(authStateRegistry, "authStateRegistry");
    this.auditService = auditService;
    this.logger = Objects.requireNonNull(logger, "logger cannot be null");
  }

  /** Attaches the proxy notification bridge (may be null). */
  public void setNetworkMessageBridge(NetworkMessageBridge bridge) {
    this.messageBridge = bridge;
  }

  private SyAuthConfig config() {
    return configSupplier.get();
  }

  /** Returns whether persistent cross-server sessions are active. */
  public boolean enabled() {
    SyAuthConfig config = config();
    return config != null && config.session().networkSessions();
  }

  private Duration ttl() {
    SyAuthConfig config = config();
    return Duration.ofMinutes(config != null ? config.session().expirationMinutes() : 30L);
  }

  /**
   * Validates a session for an arriving player. Must only be called off the main thread (pre-login
   * is asynchronous). Fails closed: any storage problem means "no session" and the player is
   * prompted normally.
   *
   * @param name visible player username
   * @param uuid player identity UUID
   * @param address client address, or null
   * @return the active session, or null when none applies
   */
  public SessionRecord validateForPreLogin(String name, UUID uuid, InetAddress address) {
    if (!enabled() || uuid == null) {
      return null;
    }
    try {
      Optional<SessionRecord> found = sessions.findValid(uuid).get(3, TimeUnit.SECONDS);
      if (found.isEmpty()) {
        return null;
      }
      SessionRecord record = found.get();
      SyAuthConfig config = config();
      if (config.session().invalidateOnIpChange() && config.privacy().storeIp()) {
        String expected = record.boundIp();
        if (expected != null && address != null) {
          String current = IpPolicy.exact(address);
          if (!expected.equals(current)) {
            logger.info("Session for " + name + " rejected: IP changed");
            sessions.revoke(uuid).join();
            return null;
          }
        }
      }
      return record;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } catch (Exception e) {
      logger.log(
          Level.WARNING,
          "Session validation failed for " + name + "; falling back to password login",
          e);
      return null;
    }
  }

  /**
   * Creates a session after a successful authentication. Safe to call for every authenticated
   * player; performs nothing when sessions are disabled.
   *
   * @param player authenticated player
   * @param method authentication method that produced the session
   */
  public void onAuthenticated(Player player, AuthMethod method) {
    if (!enabled() || player == null) {
      return;
    }
    accountService
        .lookup(player.getName())
        .thenAccept(
            opt -> {
              if (opt.isEmpty()) {
                return;
              }
              Account account = opt.get();
              sessions
                  .create(account.id(), player.getUniqueId(), ttl())
                  .thenAccept(
                      issued -> {
                        if (issued == null) {
                          return;
                        }
                        long expiresAt = issued.session().expiresAt();
                        scheduler.runSync(
                            () -> {
                              if (!player.isOnline()) {
                                return;
                              }
                              expiryCache.put(player.getUniqueId(), expiresAt);
                              fire(
                                  new PlayerSessionCreatedEvent(
                                      player, account.id(), expiresAt, method));
                              NetworkMessageBridge bridge = messageBridge;
                              if (bridge != null) {
                                bridge.sendSessionCreated(
                                    player.getUniqueId(), account.id(), expiresAt);
                              }
                            });
                      });
            });
  }

  /**
   * Authenticates a player from their centralized session (join-time restore).
   *
   * @param player joining player
   * @param record validated session record
   */
  public void restoreAndAuthenticate(Player player, SessionRecord record) {
    coordinator.setAuthenticated(player, AuthMethod.SESSION);
    onSessionRestored(player, record);
  }

  /**
   * Marks a session-authenticated join as usable on this server and records its expiry.
   *
   * @param player joining player
   * @param record restored session record
   */
  public void onSessionRestored(Player player, SessionRecord record) {
    if (player == null || record == null) {
      return;
    }
    expiryCache.put(player.getUniqueId(), record.expiresAt());
    fire(
        new PlayerServerSwitchEvent(
            player, Bukkit.getServer().getName(), true, record.expiresAt()));
  }

  /**
   * Fires the server-switch diagnostic event for a normal (non-session) join.
   *
   * @param player joining player
   * @param authenticated whether the player is authenticated
   */
  public void onServerArrival(Player player, boolean authenticated) {
    if (player == null) {
      return;
    }
    Long expiry = expiryCache.get(player.getUniqueId());
    fire(new PlayerServerSwitchEvent(player, Bukkit.getServer().getName(), authenticated, expiry));
  }

  /**
   * Revokes the player's stored session when they log out, then fires the corresponding events.
   *
   * @param player logging-out player
   */
  public void onLogout(Player player) {
    if (player == null) {
      return;
    }
    UUID uuid = player.getUniqueId();
    expiryCache.remove(uuid);
    if (!enabled()) {
      fire(new PlayerUnauthenticatedEvent(player, "logout"));
      return;
    }
    SyAuthConfig config = config();
    if (config.session().invalidateOnLogout()) {
      sessions
          .revoke(uuid)
          .thenAccept(
              revoked -> {
                scheduler.runSync(
                    () -> {
                      if (!player.isOnline()) {
                        return;
                      }
                      if (revoked != null && revoked) {
                        recordAudit(AuditType.SESSION_REVOKED, player.getName(), uuid, "logout");
                        fire(new PlayerSessionRevokedEvent(player, "logout"));
                      }
                      fire(new PlayerUnauthenticatedEvent(player, "logout"));
                    });
              });
    } else {
      fire(new PlayerUnauthenticatedEvent(player, "logout"));
    }
  }

  /**
   * Revokes every session of an account after a password change.
   *
   * @param name account username
   * @param player the online player whose sessions are revoked, or null
   */
  public void onPasswordChanged(String name, Player player) {
    if (!enabled() || name == null) {
      return;
    }
    SyAuthConfig config = config();
    if (!config.session().invalidateOnPasswordChange()) {
      return;
    }
    accountService
        .lookup(name)
        .thenAccept(
            opt -> {
              if (opt.isEmpty()) {
                return;
              }
              long accountId = opt.get().id();
              sessions
                  .revokeAllForAccount(accountId)
                  .thenAccept(
                      count -> {
                        scheduler.runSync(
                            () -> {
                              if (player != null && player.isOnline()) {
                                recordAudit(
                                    AuditType.SESSION_REVOKED,
                                    name,
                                    player.getUniqueId(),
                                    "password-change");
                                fire(new PlayerSessionRevokedEvent(player, "password-change"));
                              }
                            });
                      });
            });
  }

  /**
   * Revokes sessions for an administrator action.
   *
   * @param player online player, or null when only storage revocation is needed
   * @param accountId account whose sessions are revoked
   * @param reason fixed reason code
   * @return future completing with the number of revoked sessions
   */
  public java.util.concurrent.CompletableFuture<Integer> revokeByAccount(
      Player player, long accountId, String reason) {
    return sessions
        .revokeAllForAccount(accountId)
        .thenApply(
            count -> {
              if (player != null && player.isOnline() && count > 0) {
                scheduler.runSync(
                    () -> {
                      recordAudit(
                          AuditType.SESSION_REVOKED,
                          player.getName(),
                          player.getUniqueId(),
                          reason);
                      fire(new PlayerSessionRevokedEvent(player, reason));
                    });
              }
              return count;
            });
  }

  /**
   * Admin lookup for the newest session of an account.
   *
   * @param accountId internal account id
   * @return future with the newest session, or empty
   */
  public java.util.concurrent.CompletableFuture<Optional<SessionRecord>> findLatestByAccount(
      long accountId) {
    return sessions.findLatestByAccount(accountId);
  }

  /**
   * Admin lookup for the newest session of a player identity.
   *
   * @param playerUuid player identity UUID
   * @return future with the newest session, or empty
   */
  public java.util.concurrent.CompletableFuture<Optional<SessionRecord>> findLatest(
      UUID playerUuid) {
    return sessions.findLatest(playerUuid);
  }

  /**
   * Revokes all sessions of the given player identity (online player UUID) and marks the player
   * unauthenticated when online.
   *
   * @param player online player
   * @param reason fixed reason code
   * @return future completing with the number of revoked sessions
   */
  public java.util.concurrent.CompletableFuture<Integer> revokeAndUnauthenticate(
      Player player, String reason) {
    UUID uuid = player.getUniqueId();
    return sessions
        .revoke(uuid)
        .thenApply(
            revoked -> {
              scheduler.runSync(
                  () -> {
                    if (!player.isOnline()) {
                      return;
                    }
                    if (Boolean.TRUE.equals(revoked)) {
                      recordAudit(AuditType.SESSION_REVOKED, player.getName(), uuid, reason);
                      fire(new PlayerSessionRevokedEvent(player, reason));
                    }
                    dropAuthentication(player, reason, null, true);
                  });
              return revoked != null && revoked ? 1 : 0;
            });
  }

  /**
   * Revalidates every online player with an active local session and drops authentication for
   * sessions that are no longer valid in the shared database (expired or revoked elsewhere).
   */
  public void revalidateOnlinePlayers() {
    if (!enabled()) {
      return;
    }
    for (Player player : Bukkit.getOnlinePlayers()) {
      UUID uuid = player.getUniqueId();
      if (!authStateRegistry.isAuthenticated(player.getName())) {
        expiryCache.remove(uuid);
        continue;
      }
      sessions
          .findValid(uuid)
          .thenCompose(
              found -> {
                if (found.isPresent()) {
                  SessionRecord record = found.get();
                  boolean refresh = config() != null && config().session().refreshOnActivity();
                  if (refresh) {
                    sessions.touch(uuid, true, ttl());
                    expiryCache.put(uuid, record.expiresAt());
                  }
                  return java.util.concurrent.CompletableFuture.completedFuture(Boolean.TRUE);
                }
                return sessions
                    .findLatest(uuid)
                    .thenApply(
                        latest -> {
                          SessionRecord latestRecord = latest.orElse(null);
                          boolean revoked = latestRecord != null && latestRecord.revoked();
                          long expiredAt =
                              latestRecord != null ? latestRecord.expiresAt() : clock.millis();
                          scheduler.runSync(
                              () -> dropAfterRevalidation(player, uuid, revoked, expiredAt));
                          return Boolean.FALSE;
                        });
              });
    }
  }

  private void dropAfterRevalidation(Player player, UUID uuid, boolean revoked, long expiredAt) {
    if (!player.isOnline()) {
      expiryCache.remove(uuid);
      return;
    }
    if (!authStateRegistry.isAuthenticated(player.getName())) {
      expiryCache.remove(uuid);
      return;
    }
    if (revoked) {
      dropAuthentication(player, "session-revoked", null, true);
    } else {
      dropAuthentication(player, "session-expired", expiredAt, true);
    }
  }

  /**
   * Drops the player's authentication state, revokes the stored session, and re-presents the
   * authentication flow.
   *
   * @param player affected player
   * @param reason reason code
   * @param expiredAt expiration timestamp, or null
   * @param revokeStoredSession whether the stored session should be revoked
   */
  public void dropAuthentication(
      Player player, String reason, Long expiredAt, boolean revokeStoredSession) {
    if (player == null || !player.isOnline()) {
      return;
    }
    expiryCache.remove(player.getUniqueId());
    coordinator.invalidateSession(player.getName());
    coordinator.setUnauthenticatedRegistered(player);
    if ("session-expired".equals(reason)) {
      fire(new PlayerSessionExpiredEvent(player, expiredAt != null ? expiredAt : clock.millis()));
    }
    if ("logout".equals(reason) || "session-revoked".equals(reason) || "admin".equals(reason)) {
      fire(new PlayerSessionRevokedEvent(player, reason));
    }
    fire(new PlayerUnauthenticatedEvent(player, reason));
    if (revokeStoredSession && enabled()) {
      sessions.revoke(player.getUniqueId());
    }
    NetworkMessageBridge bridge = messageBridge;
    if (bridge != null) {
      bridge.sendSessionRevoked(player.getUniqueId(), reason);
    }
  }

  /** Purges expired session rows for diagnostics. */
  public void purgeExpiredSessions() {
    if (enabled()) {
      sessions.purgeExpired(Duration.ofHours(24));
    }
  }

  /** Returns the session service (for status display). */
  public SessionService sessions() {
    return sessions;
  }

  /** Returns the local expiry cache view. */
  public Long cachedExpiry(UUID uuid) {
    return expiryCache.get(uuid);
  }

  private void recordAudit(AuditType type, String nameKey, UUID uuid, String detail) {
    if (auditService != null) {
      coordinator.recordAudit(type, nameKey, null, detail);
    }
  }

  private void fire(org.bukkit.event.Event event) {
    try {
      plugin.getServer().getPluginManager().callEvent(event);
    } catch (Throwable ignored) {
      // listeners must never break authentication flow
    }
  }
}
