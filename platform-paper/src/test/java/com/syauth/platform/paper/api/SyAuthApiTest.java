package com.syauth.platform.paper.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.api.SyAuthProvider;
import com.syauth.api.event.AuthMethod;
import com.syauth.api.event.PlayerAuthenticatedEvent;
import com.syauth.core.account.Account;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameReservations;
import com.syauth.core.account.NameValidator;
import com.syauth.core.account.NewAccount;
import com.syauth.core.account.PasswordPolicy;
import com.syauth.core.auth.AuthState;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.crypto.Argon2idHasher;
import com.syauth.core.crypto.HashParams;
import com.syauth.core.crypto.HashService;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.StorageExecutor;
import com.syauth.platform.paper.auth.FailedAttemptTracker;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageCatalog;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import com.syauth.platform.paper.scheduler.Task;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SyAuthApiTest {

  private StorageExecutor storageExecutor;
  private HashService hashService;
  private AccountService accountService;
  private AuthStateRegistry authStateRegistry;
  private SyAuthApiImpl api;

  @BeforeEach
  void setUp() {
    SyAuthProvider.unregister();

    AccountRepository repository = new InMemoryAccountRepository();
    storageExecutor = new StorageExecutor(repository);

    HashParams params = new HashParams(32, 1, 1, 16, 32);
    hashService = new HashService(new Argon2idHasher(params), 1, 4);

    Clock clock = Clock.fixed(Instant.parse("2026-03-30T12:00:00Z"), ZoneId.of("UTC"));
    NameValidator nameValidator = new NameValidator("^[a-zA-Z0-9_]{3,16}$");
    PasswordPolicy passwordPolicy = new PasswordPolicy(6, 64);
    accountService =
        new AccountService(
            repository, storageExecutor, hashService, nameValidator, passwordPolicy, clock, false);

    authStateRegistry = new AuthStateRegistry();
    api = new SyAuthApiImpl(authStateRegistry, accountService);
  }

  @AfterEach
  void tearDown() {
    SyAuthProvider.unregister();
    if (hashService != null) {
      hashService.close();
    }
    if (storageExecutor != null) {
      storageExecutor.close();
    }
  }

  @Test
  void providerThrowsWhenUnregistered() {
    assertThrows(IllegalStateException.class, SyAuthProvider::get);
  }

  @Test
  void providerReturnsRegisteredApiAndClearsOnUnregister() {
    SyAuthProvider.register(api);
    assertSame(api, SyAuthProvider.get());

    SyAuthProvider.unregister();
    assertThrows(IllegalStateException.class, SyAuthProvider::get);
  }

  @Test
  void isAuthenticatedPlayerCheck() {
    Player player = createPlayerMock("Alex", UUID.randomUUID());

    assertFalse(api.isAuthenticated(player));
    assertFalse(api.isAuthenticated((Player) null));

    authStateRegistry.set("alex", AuthState.UNAUTHENTICATED_REGISTERED);
    assertFalse(api.isAuthenticated(player));

    authStateRegistry.set("alex", AuthState.AUTHENTICATED);
    assertTrue(api.isAuthenticated(player));
  }

  @Test
  void isAuthenticatedStringCheck() {
    assertFalse(api.isAuthenticated("Steve"));
    assertFalse(api.isAuthenticated((String) null));
    assertFalse(api.isAuthenticated("   "));

    authStateRegistry.set("steve", AuthState.UNAUTHENTICATED_NEW);
    assertFalse(api.isAuthenticated("Steve"));

    authStateRegistry.set("steve", AuthState.AUTHENTICATED);
    assertTrue(api.isAuthenticated("Steve"));
    assertTrue(api.isAuthenticated("steve"));
    assertTrue(api.isAuthenticated("STEVE"));
  }

  @Test
  void isRegisteredDelegatesToAccountService() {
    CompletableFuture<Boolean> future = api.isRegistered("Steve");
    assertFalse(future.join());

    accountService.register("Steve", "127.0.0.1", "password123".toCharArray()).join();
    assertTrue(api.isRegistered("Steve").join());
    assertTrue(api.isRegistered("steve").join());
  }

  @Test
  void coordinatorFiresPlayerAuthenticatedEvent() {
    AtomicReference<PlayerAuthenticatedEvent> firedEvent = new AtomicReference<>();
    SchedulerAdapter mockScheduler = new DirectSchedulerAdapter();
    Map<String, String> msgs = Map.of();
    MessageService messageService =
        new MessageService(new MessageCatalog(msgs, msgs, warning -> {}));
    NameReservations reservations = new NameReservations();
    FailedAttemptTracker failedAttempts = new FailedAttemptTracker();
    Clock clock = Clock.systemUTC();

    PlayerAuthCoordinator coordinator =
        new PlayerAuthCoordinator(
            authStateRegistry,
            reservations,
            failedAttempts,
            mockScheduler,
            messageService,
            this::createDefaultConfig,
            clock,
            uuid -> null,
            firedEvent::set);

    Player player = createPlayerMock("Alex", UUID.randomUUID());

    coordinator.setAuthenticated(player, AuthMethod.LOGIN);
    PlayerAuthenticatedEvent event1 = firedEvent.get();
    assertNotNull(event1);
    assertSame(player, event1.getPlayer());
    assertEquals(AuthMethod.LOGIN, event1.getMethod());
    assertNotNull(event1.getHandlers());
    assertNotNull(PlayerAuthenticatedEvent.getHandlerList());

    coordinator.setAuthenticated(player, AuthMethod.REGISTER);
    PlayerAuthenticatedEvent event2 = firedEvent.get();
    assertSame(player, event2.getPlayer());
    assertEquals(AuthMethod.REGISTER, event2.getMethod());

    coordinator.setAuthenticated(player, AuthMethod.FORCED);
    PlayerAuthenticatedEvent event3 = firedEvent.get();
    assertSame(player, event3.getPlayer());
    assertEquals(AuthMethod.FORCED, event3.getMethod());

    coordinator.shutdown();
  }

  private Player createPlayerMock(String name, UUID uuid) {
    return (Player)
        Proxy.newProxyInstance(
            Player.class.getClassLoader(),
            new Class<?>[] {Player.class},
            (proxy, method, args) -> {
              if ("getName".equals(method.getName())) {
                return name;
              }
              if ("getUniqueId".equals(method.getName())) {
                return uuid;
              }
              if ("isOnline".equals(method.getName())) {
                return true;
              }
              if ("equals".equals(method.getName())) {
                return proxy == args[0];
              }
              if ("hashCode".equals(method.getName())) {
                return uuid.hashCode();
              }
              return null;
            });
  }

  private SyAuthConfig createDefaultConfig() {
    SyAuthConfig.AuthConfig authConfig =
        new SyAuthConfig.AuthConfig(
            60,
            10,
            5,
            true,
            "^[a-zA-Z0-9_]{3,16}$",
            java.util.regex.Pattern.compile("^[a-zA-Z0-9_]{3,16}$"),
            new SyAuthConfig.PasswordConfig(6, 64),
            java.util.List.of());
    return new SyAuthConfig(
        1,
        "en",
        authConfig,
        new SyAuthConfig.HashingConfig(65536, 3, 1, 2, 8),
        new SyAuthConfig.StorageConfig("sqlite", "accounts.db"),
        new SyAuthConfig.PrivacyConfig(false),
        new SyAuthConfig.IpConfig(true, java.util.List.of()),
        new SyAuthConfig.SessionConfig(false, 10));
  }

  private static final class DirectSchedulerAdapter implements SchedulerAdapter {
    @Override
    public Task runSync(Runnable runnable) {
      runnable.run();
      return () -> {};
    }

    @Override
    public Task runAsync(Runnable runnable) {
      runnable.run();
      return () -> {};
    }

    @Override
    public Task runSyncLater(Runnable runnable, long delayTicks) {
      runnable.run();
      return () -> {};
    }

    @Override
    public Task runSyncTimer(Runnable runnable, long initialDelayTicks, long periodTicks) {
      return () -> {};
    }

    @Override
    public Task runAsyncTimer(Runnable runnable, long initialDelayTicks, long periodTicks) {
      return () -> {};
    }

    @Override
    public boolean isMainThread() {
      return true;
    }

    @Override
    public void cancelAll() {}
  }

  private static final class InMemoryAccountRepository implements AccountRepository {
    private final Map<String, Account> accounts = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public java.util.Optional<Account> findByNameLower(String nameLower) {
      return java.util.Optional.ofNullable(accounts.get(nameLower));
    }

    @Override
    public java.util.Optional<Account> findByUuid(String uuid) {
      if (uuid == null) {
        return java.util.Optional.empty();
      }
      return accounts.values().stream().filter(a -> uuid.equals(a.uuid())).findFirst();
    }

    @Override
    public boolean insert(NewAccount account) {
      if (accounts.containsKey(account.nameLower())) {
        return false;
      }
      accounts.put(
          account.nameLower(),
          new Account(
              accounts.size() + 1L,
              account.nameLower(),
              account.realName(),
              account.passwordHash(),
              account.registeredAt(),
              account.registeredIp(),
              null,
              null));
      return true;
    }

    @Override
    public boolean updatePasswordHash(String nameLower, String phcHash) {
      Account existing = accounts.get(nameLower);
      if (existing == null) {
        return false;
      }
      accounts.put(
          nameLower,
          new Account(
              existing.id(),
              existing.nameLower(),
              existing.realName(),
              phcHash,
              existing.registeredAt(),
              existing.registeredIp(),
              existing.lastLoginAt(),
              existing.lastIp()));
      return true;
    }

    @Override
    public void recordLogin(String nameLower, long atMillis, String ip) {}

    @Override
    public boolean delete(String nameLower) {
      return accounts.remove(nameLower) != null;
    }

    @Override
    public void close() {}
  }
}
