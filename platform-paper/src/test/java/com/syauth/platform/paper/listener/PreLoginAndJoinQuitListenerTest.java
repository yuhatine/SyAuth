package com.swiftlogin.platform.paper.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.swiftlogin.core.account.AccountService;
import com.swiftlogin.core.account.NameReservations;
import com.swiftlogin.core.auth.AuthState;
import com.swiftlogin.core.auth.AuthStateRegistry;
import com.swiftlogin.platform.paper.auth.FailedAttemptTracker;
import com.swiftlogin.platform.paper.auth.PlayerAuthCoordinator;
import com.swiftlogin.platform.paper.auth.PreLoginCache;
import com.swiftlogin.platform.paper.config.SwiftLoginConfig;
import com.swiftlogin.platform.paper.message.MessageCatalog;
import com.swiftlogin.platform.paper.message.MessageService;
import com.swiftlogin.platform.paper.scheduler.SchedulerAdapter;
import com.swiftlogin.platform.paper.scheduler.Task;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PreLoginAndJoinQuitListenerTest {

  private static class MutableClock extends Clock {
    private Instant current;

    MutableClock(Instant start) {
      this.current = start;
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current;
    }
  }

  private static class NoOpScheduler implements SchedulerAdapter {
    @Override
    public Task runSync(Runnable task) {
      task.run();
      return () -> {};
    }

    @Override
    public Task runAsync(Runnable task) {
      task.run();
      return () -> {};
    }

    @Override
    public Task runSyncLater(Runnable task, long delayTicks) {
      return () -> {};
    }

    @Override
    public Task runSyncTimer(Runnable task, long delayTicks, long periodTicks) {
      return () -> {};
    }

    @Override
    public Task runAsyncTimer(Runnable task, long delayTicks, long periodTicks) {
      return () -> {};
    }

    @Override
    public boolean isMainThread() {
      return true;
    }

    @Override
    public void cancelAll() {}
  }

  private MutableClock clock;
  private NameReservations reservations;
  private PreLoginCache preLoginCache;
  private MessageService messageService;
  private SwiftLoginConfig config;
  private AuthStateRegistry authStateRegistry;
  private FailedAttemptTracker failedAttemptTracker;
  private PlayerAuthCoordinator coordinator;

  @BeforeEach
  void setUp() {
    this.clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    this.reservations = new NameReservations();
    this.preLoginCache = new PreLoginCache(clock);
    this.authStateRegistry = new AuthStateRegistry();
    this.failedAttemptTracker = new FailedAttemptTracker();

    Map<String, String> msgs =
        Map.of(
            "prefix", "",
            "error.invalid-name", "Invalid username",
            "error.already-online", "Already online",
            "error.unavailable", "Unavailable",
            "error.session-lost", "Session lost",
            "prompt.login", "Please login",
            "prompt.register", "Please register");
    MessageCatalog catalog = new MessageCatalog(msgs, msgs, warning -> {});
    this.messageService = new MessageService(catalog);

    SwiftLoginConfig.AuthConfig authConfig =
        new SwiftLoginConfig.AuthConfig(
            60,
            10,
            5,
            true,
            "^[a-zA-Z0-9_]{3,16}$",
            Pattern.compile("^[a-zA-Z0-9_]{3,16}$"),
            new SwiftLoginConfig.PasswordConfig(8, 64),
            List.of());
    this.config =
        new SwiftLoginConfig(
            2,
            "en",
            authConfig,
            new SwiftLoginConfig.HashingConfig(65536, 3, 1, 2, 64),
            new SwiftLoginConfig.StorageConfig("sqlite", "accounts.db"),
            new SwiftLoginConfig.PrivacyConfig(false),
            new SwiftLoginConfig.IpConfig(true, List.of()),
            new SwiftLoginConfig.SessionConfig(false, 10));

    this.coordinator =
        new PlayerAuthCoordinator(
            authStateRegistry,
            reservations,
            failedAttemptTracker,
            new NoOpScheduler(),
            messageService,
            () -> config,
            clock,
            uuid -> null);
  }

  private static class DummyAccountRepository
      implements com.swiftlogin.core.storage.AccountRepository {
    private final boolean registered;
    private final boolean throwException;

    DummyAccountRepository(boolean registered, boolean throwException) {
      this.registered = registered;
      this.throwException = throwException;
    }

    @Override
    public Optional<com.swiftlogin.core.account.Account> findByNameLower(String nameLower) {
      if (throwException) {
        throw new com.swiftlogin.core.storage.StorageException("Database unavailable", null);
      }
      if (registered) {
        return Optional.of(
            new com.swiftlogin.core.account.Account(
                1L, nameLower, "RealName", "hash", 1000L, null, null, null));
      }
      return Optional.empty();
    }

    @Override
    public boolean insert(com.swiftlogin.core.account.NewAccount account) {
      return true;
    }

    @Override
    public boolean updatePasswordHash(String nameLower, String phcHash) {
      return true;
    }

    @Override
    public void recordLogin(String nameLower, long atMillis, String ip) {}

    @Override
    public boolean delete(String nameLower) {
      return true;
    }

    @Override
    public void close() {}
  }

  private AccountService createAccountService(boolean registered, boolean throwException) {
    DummyAccountRepository repo = new DummyAccountRepository(registered, throwException);
    com.swiftlogin.core.storage.StorageExecutor storage =
        new com.swiftlogin.core.storage.StorageExecutor(repo);
    com.swiftlogin.core.crypto.HashService hash =
        new com.swiftlogin.core.crypto.HashService(
            new com.swiftlogin.core.crypto.Argon2idHasher(
                new com.swiftlogin.core.crypto.HashParams(8, 1, 1, 16, 32)),
            1,
            1);
    com.swiftlogin.core.account.NameValidator nv =
        new com.swiftlogin.core.account.NameValidator("^[a-zA-Z0-9_]{3,16}$");
    com.swiftlogin.core.account.PasswordPolicy pp =
        new com.swiftlogin.core.account.PasswordPolicy(8, 64);

    return new AccountService(repo, storage, hash, nv, pp, clock, false);
  }

  private com.destroystokyo.paper.profile.PlayerProfile createProfile(UUID uuid, String name) {
    return (com.destroystokyo.paper.profile.PlayerProfile)
        Proxy.newProxyInstance(
            com.destroystokyo.paper.profile.PlayerProfile.class.getClassLoader(),
            new Class<?>[] {com.destroystokyo.paper.profile.PlayerProfile.class},
            (proxy, method, args) -> {
              if ("getName".equals(method.getName())) {
                return name;
              }
              if ("getId".equals(method.getName())) {
                return uuid;
              }
              return null;
            });
  }

  private Player createMockPlayer(
      UUID uuid, String name, AtomicBoolean online, AtomicReference<Component> kickedReason) {
    return (Player)
        Proxy.newProxyInstance(
            Player.class.getClassLoader(),
            new Class<?>[] {Player.class},
            (proxy, method, args) -> {
              switch (method.getName()) {
                case "getUniqueId":
                  return uuid;
                case "getName":
                  return name;
                case "isOnline":
                  return online.get();
                case "kick":
                  if (args != null && args.length > 0 && args[0] instanceof Component c) {
                    kickedReason.set(c);
                  }
                  online.set(false);
                  return null;
                case "sendMessage":
                  return null;
                case "getAddress":
                  return new InetSocketAddress("198.51.100.1", 25565);
                case "equals":
                  return proxy == args[0];
                case "hashCode":
                  return uuid.hashCode();
                default:
                  return null;
              }
            });
  }

  @Test
  void preLoginRejectsInvalidUsername() throws Exception {
    AccountService service = createAccountService(false, false);
    PreLoginListener listener =
        new PreLoginListener(
            service,
            reservations,
            preLoginCache,
            messageService,
            () -> config,
            Logger.getAnonymousLogger());

    UUID uuid = UUID.randomUUID();
    InetAddress ip = InetAddress.getByName("127.0.0.1");
    AsyncPlayerPreLoginEvent event =
        new AsyncPlayerPreLoginEvent(
            "bad*name!", ip, ip, uuid, createProfile(uuid, "bad*name!"), "localhost");

    listener.onAsyncPlayerPreLogin(event);

    assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, event.getLoginResult());
    assertTrue(preLoginCache.get(uuid).isEmpty());
  }

  @Test
  void preLoginRejectsAlreadyReservedName() throws Exception {
    AccountService service = createAccountService(false, false);
    PreLoginListener listener =
        new PreLoginListener(
            service,
            reservations,
            preLoginCache,
            messageService,
            () -> config,
            Logger.getAnonymousLogger());

    reservations.reserve("Steve", UUID.randomUUID());

    UUID uuid = UUID.randomUUID();
    InetAddress ip = InetAddress.getByName("127.0.0.1");
    AsyncPlayerPreLoginEvent event =
        new AsyncPlayerPreLoginEvent(
            "Steve", ip, ip, uuid, createProfile(uuid, "Steve"), "localhost");

    listener.onAsyncPlayerPreLogin(event);

    assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, event.getLoginResult());
    assertTrue(preLoginCache.get(uuid).isEmpty());
  }

  @Test
  void preLoginCachesSuccessfulLookup() throws Exception {
    AccountService service = createAccountService(true, false);
    PreLoginListener listener =
        new PreLoginListener(
            service,
            reservations,
            preLoginCache,
            messageService,
            () -> config,
            Logger.getAnonymousLogger());

    UUID uuid = UUID.randomUUID();
    InetAddress ip = InetAddress.getByName("127.0.0.1");
    AsyncPlayerPreLoginEvent event =
        new AsyncPlayerPreLoginEvent(
            "Steve", ip, ip, uuid, createProfile(uuid, "Steve"), "localhost");

    listener.onAsyncPlayerPreLogin(event);

    assertEquals(AsyncPlayerPreLoginEvent.Result.ALLOWED, event.getLoginResult());
    assertTrue(preLoginCache.get(uuid).isPresent());
    assertTrue(preLoginCache.get(uuid).get().registered());
  }

  @Test
  void preLoginStorageFailureFailsClosed() throws Exception {
    AccountService service = createAccountService(false, true);
    PreLoginListener listener =
        new PreLoginListener(
            service,
            reservations,
            preLoginCache,
            messageService,
            () -> config,
            Logger.getAnonymousLogger());

    UUID uuid = UUID.randomUUID();
    InetAddress ip = InetAddress.getByName("127.0.0.1");
    AsyncPlayerPreLoginEvent event =
        new AsyncPlayerPreLoginEvent(
            "Steve", ip, ip, uuid, createProfile(uuid, "Steve"), "localhost");

    listener.onAsyncPlayerPreLogin(event);

    assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, event.getLoginResult());
    assertTrue(preLoginCache.get(uuid).isEmpty());
  }

  @Test
  void loginEventReservesAndReleasesOnDisallow() {
    AccountService service = createAccountService(true, false);
    PreLoginListener listener =
        new PreLoginListener(
            service,
            reservations,
            preLoginCache,
            messageService,
            () -> config,
            Logger.getAnonymousLogger());

    UUID uuid = UUID.randomUUID();
    Player player =
        createMockPlayer(uuid, "Steve", new AtomicBoolean(true), new AtomicReference<>());

    PlayerLoginEvent event =
        new PlayerLoginEvent(player, "localhost", InetAddress.getLoopbackAddress());
    listener.onPlayerLogin(event);

    assertEquals(PlayerLoginEvent.Result.ALLOWED, event.getResult());
    assertTrue(reservations.isReserved("Steve"));

    // If another plugin subsequently disallows the login
    event.disallow(PlayerLoginEvent.Result.KICK_BANNED, Component.text("Banned by another plugin"));
    listener.onPlayerLoginMonitor(event);

    // Reservation must be released
    assertFalse(reservations.isReserved("Steve"));
  }

  @Test
  void joinWithoutCacheEntryFailsClosed() {
    JoinQuitListener listener = new JoinQuitListener(preLoginCache, coordinator, messageService);

    UUID uuid = UUID.randomUUID();
    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    Player player = createMockPlayer(uuid, "Steve", online, kickedReason);

    PlayerJoinEvent event = new PlayerJoinEvent(player, (Component) null);
    listener.onPlayerJoin(event);

    assertFalse(online.get());
    assertTrue(kickedReason.get() != null);
    assertFalse(authStateRegistry.get("Steve").isPresent());
  }

  @Test
  void joinWithCacheEntryInitializesStateAndQuitCleansUp() {
    JoinQuitListener listener = new JoinQuitListener(preLoginCache, coordinator, messageService);

    UUID uuid = UUID.randomUUID();
    preLoginCache.put(uuid, "Alex", false); // unauthenticated new
    reservations.reserve("Alex", uuid);

    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    Player player = createMockPlayer(uuid, "Alex", online, kickedReason);

    PlayerJoinEvent joinEvent = new PlayerJoinEvent(player, (Component) null);
    listener.onPlayerJoin(joinEvent);

    assertTrue(online.get());
    assertEquals(Optional.of(AuthState.UNAUTHENTICATED_NEW), authStateRegistry.get("Alex"));

    // Now player disconnects
    PlayerQuitEvent quitEvent =
        new PlayerQuitEvent(player, (Component) null, PlayerQuitEvent.QuitReason.DISCONNECTED);
    listener.onPlayerQuit(quitEvent);

    assertFalse(authStateRegistry.get("Alex").isPresent());
    assertFalse(reservations.isReserved("Alex"));
    coordinator.shutdown();
  }

  @Test
  void joinWithActiveSessionRestoresAuthenticationAutomatically() {
    this.config =
        new SwiftLoginConfig(
            2,
            "en",
            config.auth(),
            config.hashing(),
            config.storage(),
            config.privacy(),
            new SwiftLoginConfig.IpConfig(true, List.of()),
            new SwiftLoginConfig.SessionConfig(true, 10));

    UUID uuid = UUID.randomUUID();
    coordinator.sessionStore().remember("Steve", "198.51.100.1", java.time.Duration.ofMinutes(10));
    preLoginCache.put(uuid, "Steve", true);

    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    Player player = createMockPlayer(uuid, "Steve", online, kickedReason);

    JoinQuitListener listener = new JoinQuitListener(preLoginCache, coordinator, messageService);
    PlayerJoinEvent joinEvent = new PlayerJoinEvent(player, (Component) null);
    listener.onPlayerJoin(joinEvent);

    assertTrue(online.get());
    assertEquals(Optional.of(AuthState.AUTHENTICATED), authStateRegistry.get("Steve"));
    assertFalse(coordinator.pendingSessions().containsKey(uuid));
    coordinator.shutdown();
  }

  @Test
  void quitWhenAuthenticatedSavesSessionIfEnabled() {
    this.config =
        new SwiftLoginConfig(
            2,
            "en",
            config.auth(),
            config.hashing(),
            config.storage(),
            config.privacy(),
            new SwiftLoginConfig.IpConfig(true, List.of()),
            new SwiftLoginConfig.SessionConfig(true, 10));

    UUID uuid = UUID.randomUUID();
    coordinator.setAuthenticated(
        createMockPlayer(uuid, "Steve", new AtomicBoolean(true), new AtomicReference<>()),
        com.swiftlogin.api.event.AuthMethod.LOGIN);

    Player player =
        createMockPlayer(uuid, "Steve", new AtomicBoolean(true), new AtomicReference<>());
    JoinQuitListener listener = new JoinQuitListener(preLoginCache, coordinator, messageService);

    PlayerQuitEvent quitEvent =
        new PlayerQuitEvent(player, (Component) null, PlayerQuitEvent.QuitReason.DISCONNECTED);
    listener.onPlayerQuit(quitEvent);

    assertTrue(coordinator.sessionStore().tryRestore("Steve", "198.51.100.1"));
    coordinator.shutdown();
  }
}
