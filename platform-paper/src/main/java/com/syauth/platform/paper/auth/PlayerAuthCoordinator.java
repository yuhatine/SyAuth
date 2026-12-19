package com.syauth.platform.paper.auth;

import com.syauth.api.event.AuthMethod;
import com.syauth.api.event.PlayerAuthenticatedEvent;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.account.NameReservations;
import com.syauth.core.audit.AuditEvent;
import com.syauth.core.audit.AuditService;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.AuthState;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.auth.LoginThrottle;
import com.syauth.core.auth.SessionStore;
import com.syauth.core.net.IpPolicy;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import com.syauth.platform.paper.scheduler.Task;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Central coordinator managing player authentication state transitions, failed attempt limits, name
 * reservations, reminder prompts, and login session timeouts.
 */
public final class PlayerAuthCoordinator {

  private final AuthStateRegistry authStateRegistry;
  private final NameReservations nameReservations;
  private final FailedAttemptTracker failedAttempts;
  private final SchedulerAdapter schedulerAdapter;
  private final MessageService messageService;
  private final Supplier<SyAuthConfig> configSupplier;
  private final Clock clock;
  private final Function<UUID, Player> playerLookup;
  private final Consumer<PlayerAuthenticatedEvent> eventDispatcher;
  private final SessionStore sessionStore;
  private final LoginThrottle throttle;
  private final AuditService auditService;
  private final ConcurrentHashMap<UUID, PendingAuthSession> pendingSessions =
      new ConcurrentHashMap<>();

  private final Task auditTask;
  private volatile Consumer<AuthSuccessContext> onAuthenticatedHook;
  private volatile SessionStartHook sessionStartHook;
  private volatile PromptSuppressor promptSuppressor;

  public record AuthSuccessContext(Player player, String method) {}

  /**
   * Hook invoked when an unauthenticated session starts. Returning true suppresses the chat prompt.
   */
  public interface SessionStartHook {
    boolean onSessionStarted(Player player, AuthState initialState);
  }

  /** Predicate consulted before periodic chat reminder prompts. */
  public interface PromptSuppressor {
    boolean shouldSuppress(UUID uuid);
  }

  public record PendingAuthSession(
      UUID uuid, String name, Instant joinedAt, Instant lastPromptAt, boolean timeoutPaused) {
    public PendingAuthSession {
      Objects.requireNonNull(uuid, "uuid cannot be null");
      Objects.requireNonNull(name, "name cannot be null");
      Objects.requireNonNull(joinedAt, "joinedAt cannot be null");
      Objects.requireNonNull(lastPromptAt, "lastPromptAt cannot be null");
    }

    public PendingAuthSession(UUID uuid, String name, Instant joinedAt, Instant lastPromptAt) {
      this(uuid, name, joinedAt, lastPromptAt, false);
    }

    public PendingAuthSession withLastPromptAt(Instant newPromptAt) {
      return new PendingAuthSession(uuid, name, joinedAt, newPromptAt, timeoutPaused);
    }
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock) {
    this(
        authStateRegistry,
        nameReservations,
        failedAttempts,
        schedulerAdapter,
        messageService,
        configSupplier,
        clock,
        new SessionStore(clock));
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock,
      SessionStore sessionStore) {
    this(
        authStateRegistry,
        nameReservations,
        failedAttempts,
        schedulerAdapter,
        messageService,
        configSupplier,
        clock,
        sessionStore,
        Bukkit::getPlayer,
        event -> {
          try {
            Bukkit.getPluginManager().callEvent(event);
          } catch (Throwable ignored) {
          }
        });
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock,
      Function<UUID, Player> playerLookup) {
    this(
        authStateRegistry,
        nameReservations,
        failedAttempts,
        schedulerAdapter,
        messageService,
        configSupplier,
        clock,
        new SessionStore(clock),
        playerLookup,
        event -> {
          try {
            Bukkit.getPluginManager().callEvent(event);
          } catch (Throwable ignored) {
          }
        });
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock,
      Function<UUID, Player> playerLookup,
      Consumer<PlayerAuthenticatedEvent> eventDispatcher) {
    this(
        authStateRegistry,
        nameReservations,
        failedAttempts,
        schedulerAdapter,
        messageService,
        configSupplier,
        clock,
        new SessionStore(clock),
        playerLookup,
        eventDispatcher);
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock,
      SessionStore sessionStore,
      Function<UUID, Player> playerLookup,
      Consumer<PlayerAuthenticatedEvent> eventDispatcher) {
    this(
        authStateRegistry,
        nameReservations,
        failedAttempts,
        schedulerAdapter,
        messageService,
        configSupplier,
        clock,
        sessionStore,
        null,
        playerLookup,
        eventDispatcher);
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock,
      SessionStore sessionStore,
      LoginThrottle throttle,
      Function<UUID, Player> playerLookup,
      Consumer<PlayerAuthenticatedEvent> eventDispatcher) {
    this(
        authStateRegistry,
        nameReservations,
        failedAttempts,
        schedulerAdapter,
        messageService,
        configSupplier,
        clock,
        sessionStore,
        throttle,
        null,
        playerLookup,
        eventDispatcher);
  }

  public PlayerAuthCoordinator(
      AuthStateRegistry authStateRegistry,
      NameReservations nameReservations,
      FailedAttemptTracker failedAttempts,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Clock clock,
      SessionStore sessionStore,
      LoginThrottle throttle,
      AuditService auditService,
      Function<UUID, Player> playerLookup,
      Consumer<PlayerAuthenticatedEvent> eventDispatcher) {
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.nameReservations =
        Objects.requireNonNull(nameReservations, "nameReservations cannot be null");
    this.failedAttempts = Objects.requireNonNull(failedAttempts, "failedAttempts cannot be null");
    this.schedulerAdapter =
        Objects.requireNonNull(schedulerAdapter, "schedulerAdapter cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.sessionStore = sessionStore != null ? sessionStore : new SessionStore(clock);
    this.throttle =
        throttle != null
            ? throttle
            : new LoginThrottle(
                clock,
                configSupplier.get() != null
                    ? configSupplier.get().bruteForce().toRules()
                    : new LoginThrottle.Rules(
                        true,
                        600,
                        2,
                        3600,
                        new LoginThrottle.ScopeRule(5, 60),
                        new LoginThrottle.ScopeRule(15, 120),
                        new LoginThrottle.ScopeRule(30, 60)));
    this.auditService = auditService;
    this.playerLookup = Objects.requireNonNull(playerLookup, "playerLookup cannot be null");
    this.eventDispatcher = eventDispatcher;

    this.auditTask = schedulerAdapter.runSyncTimer(this::auditPendingSessions, 20L, 20L);
  }

  public void setOnAuthenticatedHook(Consumer<AuthSuccessContext> hook) {
    this.onAuthenticatedHook = hook;
  }

  /** Sets the unauthenticated-session-start hook (used by the dialog layer). */
  public void setSessionStartHook(SessionStartHook hook) {
    this.sessionStartHook = hook;
  }

  /** Sets the prompt suppressor (used by the dialog layer). */
  public void setPromptSuppressor(PromptSuppressor suppressor) {
    this.promptSuppressor = suppressor;
  }

  /**
   * Starts an unauthenticated session for a newly joined player and sends initial prompt.
   *
   * @param player joined player
   * @param initialState initial auth state
   */
  public void startSession(Player player, AuthState initialState) {
    startSession(player, initialState, false);
  }

  /**
   * Starts an unauthenticated session with optional timeout pause for challenge verification.
   *
   * @param player joined player
   * @param initialState initial auth state
   * @param pauseTimeout whether login timeout and prompt should be paused
   */
  public void startSession(Player player, AuthState initialState, boolean pauseTimeout) {
    Objects.requireNonNull(player, "player cannot be null");
    Objects.requireNonNull(initialState, "initialState cannot be null");

    String key = NameNormalizer.toKey(player.getName());
    authStateRegistry.set(key, initialState);

    Instant now = clock.instant();
    pendingSessions.put(
        player.getUniqueId(),
        new PendingAuthSession(player.getUniqueId(), player.getName(), now, now, pauseTimeout));

    if (!pauseTimeout) {
      SessionStartHook hook = sessionStartHook;
      boolean handled = hook != null && hook.onSessionStarted(player, initialState);
      if (!handled) {
        String promptKey =
            (initialState == AuthState.UNAUTHENTICATED_REGISTERED)
                ? "prompt.login"
                : "prompt.register";
        messageService.send(player, promptKey);
      }
    }
  }

  public void pauseTimeout(UUID uuid) {
    if (uuid != null) {
      pendingSessions.computeIfPresent(
          uuid,
          (u, s) ->
              new PendingAuthSession(s.uuid(), s.name(), s.joinedAt(), s.lastPromptAt(), true));
    }
  }

  public void resumeTimeout(UUID uuid) {
    if (uuid != null) {
      Instant now = clock.instant();
      pendingSessions.computeIfPresent(
          uuid, (u, s) -> new PendingAuthSession(s.uuid(), s.name(), now, now, false));
    }
  }

  /**
   * Transitions a player to the {@link AuthState#AUTHENTICATED} state, fires {@link
   * PlayerAuthenticatedEvent}, and resets failed attempts.
   *
   * @param player player to authenticate
   * @param method authentication method
   */
  public void setAuthenticated(Player player, AuthMethod method) {
    Objects.requireNonNull(player, "player cannot be null");
    Objects.requireNonNull(method, "method cannot be null");
    String key = NameNormalizer.toKey(player.getName());
    authStateRegistry.set(key, AuthState.AUTHENTICATED);
    failedAttempts.reset(key);
    pendingSessions.remove(player.getUniqueId());

    if (eventDispatcher != null) {
      eventDispatcher.accept(new PlayerAuthenticatedEvent(player, method));
    }

    Consumer<AuthSuccessContext> hook = onAuthenticatedHook;
    if (hook != null) {
      hook.accept(new AuthSuccessContext(player, method.name().toLowerCase(java.util.Locale.ROOT)));
    }
  }

  /**
   * Transitions a player to the {@link AuthState#AUTHENTICATED} state using string method name.
   *
   * @param player player to authenticate
   * @param method authentication method ("login", "register", "forced")
   */
  public void setAuthenticated(Player player, String method) {
    AuthMethod authMethod;
    try {
      authMethod = AuthMethod.valueOf(method.toUpperCase(java.util.Locale.ROOT));
    } catch (Exception e) {
      authMethod = AuthMethod.FORCED;
    }
    setAuthenticated(player, authMethod);
  }

  /**
   * Sets a player's state to {@link AuthState#UNAUTHENTICATED_REGISTERED}.
   *
   * @param player target player
   */
  public void setUnauthenticatedRegistered(Player player) {
    Objects.requireNonNull(player, "player cannot be null");
    String key = NameNormalizer.toKey(player.getName());
    authStateRegistry.set(key, AuthState.UNAUTHENTICATED_REGISTERED);

    Instant now = clock.instant();
    pendingSessions.put(
        player.getUniqueId(),
        new PendingAuthSession(player.getUniqueId(), player.getName(), now, now));
    SessionStartHook hook = sessionStartHook;
    boolean handled =
        hook != null && hook.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED);
    if (!handled) {
      messageService.send(player, "prompt.login");
    }
  }

  /**
   * Sets a player's state to {@link AuthState#UNAUTHENTICATED_NEW}.
   *
   * @param player target player
   */
  public void setUnauthenticatedNew(Player player) {
    Objects.requireNonNull(player, "player cannot be null");
    String key = NameNormalizer.toKey(player.getName());
    authStateRegistry.set(key, AuthState.UNAUTHENTICATED_NEW);

    Instant now = clock.instant();
    pendingSessions.put(
        player.getUniqueId(),
        new PendingAuthSession(player.getUniqueId(), player.getName(), now, now));
    messageService.send(player, "prompt.register");
  }

  /**
   * Records a failed login attempt for a player, kicking if the configured threshold is reached.
   *
   * @param player target player
   * @return true if the player exceeded max attempts and was kicked
   */
  public boolean recordFailedAttempt(Player player) {
    Objects.requireNonNull(player, "player cannot be null");
    String key = NameNormalizer.toKey(player.getName());
    int attempts = failedAttempts.incrementAndGet(key);
    int max = configSupplier.get().auth().maxFailedAttempts();

    if (attempts >= max) {
      schedulerAdapter.runSync(
          () -> {
            if (player.isOnline()) {
              player.kick(messageService.render("auth.too-many-attempts"));
            }
          });
      return true;
    }
    return false;
  }

  /**
   * Resets the failed attempts counter for a player.
   *
   * @param name player username
   */
  public void resetFailedAttempts(String name) {
    failedAttempts.reset(name);
  }

  /**
   * Ends a player session upon disconnect, clearing auth state, attempts, reservations, and pending
   * prompts.
   *
   * @param player quitting player
   */
  public void endSession(Player player) {
    if (player != null) {
      String key = NameNormalizer.toKey(player.getName());
      boolean wasAuthenticated = authStateRegistry.isAuthenticated(key);
      SyAuthConfig config = configSupplier.get();
      if (wasAuthenticated && config != null && config.session().enabled()) {
        InetSocketAddress addr = player.getAddress();
        if (addr != null && addr.getAddress() != null) {
          IpPolicy policy =
              new IpPolicy(config.ip().treatLoopbackAsUnusable(), config.ip().exemptAddresses());
          Optional<String> ipKey = policy.key(addr.getAddress());
          if (ipKey.isPresent()) {
            sessionStore.remember(
                key, ipKey.get(), Duration.ofMinutes(config.session().timeoutMinutes()));
          }
        }
      }
      authStateRegistry.remove(key);
      failedAttempts.reset(key);
      nameReservations.release(player.getName(), player.getUniqueId());
      pendingSessions.remove(player.getUniqueId());
    }
  }

  /**
   * Attempts to automatically restore a player's session based on their IP address.
   *
   * @param player joined player
   * @return true if session was restored and player was authenticated
   */
  public boolean tryRestoreSession(Player player) {
    SyAuthConfig config = configSupplier.get();
    if (config == null || !config.session().enabled()) {
      return false;
    }
    InetSocketAddress addr = player.getAddress();
    if (addr == null || addr.getAddress() == null) {
      return false;
    }
    IpPolicy policy =
        new IpPolicy(config.ip().treatLoopbackAsUnusable(), config.ip().exemptAddresses());
    Optional<String> ipKey = policy.key(addr.getAddress());
    if (ipKey.isEmpty()) {
      return false;
    }
    String key = NameNormalizer.toKey(player.getName());
    if (sessionStore.tryRestore(key, ipKey.get())) {
      recordAudit(AuditType.SESSION_RESTORED, key, IpPolicy.exact(addr.getAddress()), null);
      setAuthenticated(player, AuthMethod.SESSION);
      messageService.send(player, "session.restored");
      return true;
    }
    return false;
  }

  /**
   * Invalidates any active auto-login session for the given player name.
   *
   * @param name player username
   */
  public void invalidateSession(String name) {
    if (name != null) {
      sessionStore.invalidate(name);
    }
  }

  public SessionStore sessionStore() {
    return sessionStore;
  }

  public LoginThrottle throttle() {
    return throttle;
  }

  public LoginThrottle.Decision checkThrottle(Player player) {
    if (throttle == null || player == null) {
      return new LoginThrottle.Decision.Allowed();
    }
    return throttle.check(player.getName(), getPlayerIpKey(player));
  }

  public void recordThrottleFailure(Player player) {
    if (throttle != null && player != null) {
      throttle.recordFailure(player.getName(), getPlayerIpKey(player));
    }
  }

  public void recordThrottleSuccess(Player player) {
    if (throttle != null && player != null) {
      throttle.recordSuccess(player.getName(), getPlayerIpKey(player));
    }
  }

  public Optional<String> getPlayerIpKey(Player player) {
    if (player == null) {
      return Optional.empty();
    }
    SyAuthConfig config = configSupplier.get();
    if (config == null) {
      return Optional.empty();
    }
    InetSocketAddress addr = player.getAddress();
    if (addr == null || addr.getAddress() == null) {
      return Optional.empty();
    }
    IpPolicy policy =
        new IpPolicy(config.ip().treatLoopbackAsUnusable(), config.ip().exemptAddresses());
    return policy.key(addr.getAddress());
  }

  /** Periodic check executed every 20 ticks to send reminder prompts and kick timed-out players. */
  public void auditPendingSessions() {
    Instant now = clock.instant();
    SyAuthConfig config = configSupplier.get();
    long timeoutSeconds = config.auth().loginTimeoutSeconds();
    long reminderSeconds = config.auth().reminderIntervalSeconds();

    for (PendingAuthSession session : pendingSessions.values()) {
      Player player = playerLookup.apply(session.uuid());
      if (player == null || !player.isOnline()) {
        pendingSessions.remove(session.uuid());
        continue;
      }

      String key = NameNormalizer.toKey(player.getName());
      if (authStateRegistry.isAuthenticated(key)) {
        pendingSessions.remove(session.uuid());
        continue;
      }

      if (session.timeoutPaused()) {
        continue;
      }

      long elapsedSeconds = Duration.between(session.joinedAt(), now).toSeconds();
      if (elapsedSeconds >= timeoutSeconds) {
        pendingSessions.remove(session.uuid());
        player.kick(messageService.render("auth.timeout"));
        continue;
      }

      long elapsedSincePrompt = Duration.between(session.lastPromptAt(), now).toSeconds();
      if (elapsedSincePrompt >= reminderSeconds) {
        PromptSuppressor suppressor = promptSuppressor;
        if (suppressor != null && suppressor.shouldSuppress(session.uuid())) {
          pendingSessions.put(session.uuid(), session.withLastPromptAt(now));
          continue;
        }
        Optional<AuthState> state = authStateRegistry.get(key);
        String promptKey =
            (state.isPresent() && state.get() == AuthState.UNAUTHENTICATED_REGISTERED)
                ? "prompt.login"
                : "prompt.register";
        messageService.send(player, promptKey);
        pendingSessions.put(session.uuid(), session.withLastPromptAt(now));
      }
    }
  }

  /** Cancels the periodic audit task and clears all session tracking. */
  public void shutdown() {
    if (auditTask != null) {
      auditTask.cancel();
    }
    pendingSessions.clear();
  }

  public AuthStateRegistry authStateRegistry() {
    return authStateRegistry;
  }

  public NameReservations nameReservations() {
    return nameReservations;
  }

  public FailedAttemptTracker failedAttempts() {
    return failedAttempts;
  }

  public ConcurrentHashMap<UUID, PendingAuthSession> pendingSessions() {
    return pendingSessions;
  }

  public void recordAudit(AuditType type, String nameLower, String ip, String detail) {
    if (auditService != null) {
      auditService.record(new AuditEvent(clock.millis(), type, nameLower, ip, detail));
    }
  }

  public AuditService auditService() {
    return auditService;
  }

  public Clock clock() {
    return clock;
  }
}
