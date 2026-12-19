package com.syauth.platform.paper.bedrock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.api.event.AuthMethod;
import com.syauth.api.event.PlayerAuthenticatedEvent;
import com.syauth.core.account.Account;
import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameReservations;
import com.syauth.core.account.NameValidator;
import com.syauth.core.account.NewAccount;
import com.syauth.core.account.PasswordPolicy;
import com.syauth.core.auth.AuthState;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.auth.SessionStore;
import com.syauth.core.crypto.Argon2idHasher;
import com.syauth.core.crypto.HashParams;
import com.syauth.core.crypto.HashService;
import com.syauth.core.storage.SqliteAccountRepository;
import com.syauth.core.storage.StorageExecutor;
import com.syauth.platform.paper.auth.FailedAttemptTracker;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.config.ConfigLoadResult;
import com.syauth.platform.paper.config.ConfigLoader;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageCatalog;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import com.syauth.platform.paper.scheduler.Task;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BedrockAuthServiceTest {

  private static final UUID BEDROCK_UUID = UUID.fromString("00000000-0000-0000-0000-000000000099");
  private static final UUID JAVA_UUID = UUID.fromString("00000000-0000-0000-0000-000000000055");

  private static final String BASE_YAML =
      """
      config-version: 4
      language: en
      auth:
        name-pattern: "^[A-Za-z0-9_]{3,16}$"
        password:
          min-length: 8
          max-length: 64
      """;

  private static final Map<String, String> FALLBACK_MESSAGES =
      Map.of(
          "prefix", "&8[&bSyAuth&8]&r ",
          "bedrock.auto-login", "&aBedrock account verified.",
          "bedrock.auto-register", "&aBedrock account created.",
          "bedrock.name-collision", "&cUsername belongs to another account.",
          "register.ip-limit", "&cIP limit {max}.",
          "error.busy", "&cBusy.",
          "error.unavailable", "&cUnavailable.",
          "prompt.login", "&eLogin.",
          "prompt.register", "&eRegister.");

  private final Map<UUID, AtomicReference<Component>> kicks = new ConcurrentHashMap<>();
  private final List<PlayerAuthenticatedEvent> dispatchedEvents = new CopyOnWriteArrayList<>();

  private MutableClock clock;
  private SqliteAccountRepository repository;
  private StorageExecutor storageExecutor;
  private HashService hashService;
  private AccountService accountService;
  private AuthStateRegistry authStateRegistry;
  private PlayerAuthCoordinator coordinator;
  private MessageService messageService;
  private SyAuthConfig config;
  private FloodgateBridge bridge;
  private BedrockAuthService service;

  @BeforeEach
  void setUp(@TempDir Path tempDir) {
    this.clock = new MutableClock(Instant.ofEpochMilli(1700000000000L));
    this.repository = new SqliteAccountRepository(tempDir.resolve("bedrock-platform.db"));
    this.storageExecutor = new StorageExecutor(repository);
    this.hashService = new HashService(new Argon2idHasher(new HashParams(64, 1, 1, 16, 32)), 1, 4);
    this.accountService =
        new AccountService(
            repository,
            storageExecutor,
            hashService,
            new NameValidator("^[A-Za-z0-9_]{3,16}$"),
            new PasswordPolicy(8, 64),
            clock,
            true);
    this.authStateRegistry = new AuthStateRegistry();
    this.messageService =
        new MessageService(new MessageCatalog(Map.of(), FALLBACK_MESSAGES, warning -> {}));
    this.config = loadConfig();
    this.bridge = new FakeFloodgateBridge(true).withIdentity(BEDROCK_UUID, ".Steve");
    this.coordinator =
        new PlayerAuthCoordinator(
            authStateRegistry,
            new NameReservations(),
            new FailedAttemptTracker(),
            new DirectScheduler(),
            messageService,
            () -> config,
            clock,
            new SessionStore(clock),
            null,
            null,
            uuid -> null,
            dispatchedEvents::add);
    this.service = newService();
  }

  @AfterEach
  void tearDown() {
    if (hashService != null) {
      hashService.close();
    }
    if (storageExecutor != null) {
      storageExecutor.close();
    }
    if (repository != null) {
      repository.close();
    }
  }

  private BedrockAuthService newService() {
    return new BedrockAuthService(
        bridge,
        () -> config,
        accountService,
        coordinator,
        messageService,
        new DirectScheduler(),
        null,
        Logger.getAnonymousLogger());
  }

  private static SyAuthConfig loadConfig() {
    return parseConfig(BASE_YAML, yaml -> {});
  }

  private static SyAuthConfig parseConfig(String yamlText, Consumer<YamlConfiguration> mutation) {
    YamlConfiguration yaml = new YamlConfiguration();
    try {
      yaml.load(new StringReader(yamlText));
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
    mutation.accept(yaml);
    ConfigLoadResult result = ConfigLoader.load(yaml);
    if (!result.isValid()) {
      throw new IllegalStateException("test config invalid: " + result.errors());
    }
    return result.config().orElseThrow();
  }

  private SyAuthConfig configWith(Consumer<YamlConfiguration> mutation) {
    return parseConfig(BASE_YAML, mutation);
  }

  @Test
  void autoRegistersVerifiedBedrockPlayer() {
    Player player = player(BEDROCK_UUID, ".Steve");
    service.handleJoin(player);

    waitUntil(() -> dispatchedEvents.size() == 1);
    assertTrue(authStateRegistry.isAuthenticated(".steve"));
    assertEquals(1, dispatchedEvents.size());
    PlayerAuthenticatedEvent event = dispatchedEvents.get(0);
    assertEquals(AuthMethod.BEDROCK_AUTO_REGISTER, event.getMethod());
    assertTrue(event.isBedrock());
  }

  @Test
  void autoLoginVerifiedBedrockPlayerWithExistingAccount() {
    repository.insert(
        new NewAccount(
            ".steve",
            ".Steve",
            "$argon2id$v=19$m=8,t=1,p=1$aaaa$bbbb",
            1000L,
            null,
            BEDROCK_UUID.toString(),
            AccountPlatform.BEDROCK));

    Player player = player(BEDROCK_UUID, ".Steve");
    service.handleJoin(player);

    waitUntil(() -> dispatchedEvents.size() == 1);
    assertTrue(authStateRegistry.isAuthenticated(".steve"));
    assertEquals(1, dispatchedEvents.size());
    assertEquals(AuthMethod.BEDROCK_AUTO_LOGIN, dispatchedEvents.get(0).getMethod());
    Account stored = repository.findByUuid(BEDROCK_UUID.toString()).orElseThrow();
    assertNotNull(stored.lastLoginAt());
  }

  @Test
  void javaOwnedNameIsNeverAutoAuthenticatedToBedrockPlayer() {
    repository.insert(
        new NewAccount("steve", "Steve", "$argon2id$v=19$m=8,t=1,p=1$aaaa$bbbb", 1000L, null));

    Player player = player(BEDROCK_UUID, "Steve");
    service.handleJoin(player);

    waitUntil(() -> kicks.get(BEDROCK_UUID) != null && kicks.get(BEDROCK_UUID).get() != null);
    assertNotNull(kicks.get(BEDROCK_UUID).get());
    assertFalse(authStateRegistry.isAuthenticated("steve"));
    assertTrue(dispatchedEvents.isEmpty());
    Account stored = repository.findByNameLower("steve").orElseThrow();
    assertFalse(stored.bedrock());
  }

  @Test
  void collisionFallsBackToPromptWhenPreventionDisabled() {
    repository.insert(
        new NewAccount("steve", "Steve", "$argon2id$v=19$m=8,t=1,p=1$aaaa$bbbb", 1000L, null));
    this.config = configWith(yaml -> yaml.set("bedrock.identity.prevent-name-collision", false));

    Player player = player(BEDROCK_UUID, "Steve");
    service.handleJoin(player);

    waitUntil(() -> authStateRegistry.get("steve").isPresent());
    assertEquals(
        AuthState.UNAUTHENTICATED_REGISTERED, authStateRegistry.get("steve").orElseThrow());
    assertTrue(dispatchedEvents.isEmpty());
    assertNull(kicks.get(BEDROCK_UUID) == null ? null : kicks.get(BEDROCK_UUID).get());
  }

  @Test
  void disabledAutoLoginStartsNormalPromptFlow() {
    repository.insert(
        new NewAccount(
            ".steve",
            ".Steve",
            "$argon2id$v=19$m=8,t=1,p=1$aaaa$bbbb",
            1000L,
            null,
            BEDROCK_UUID.toString(),
            AccountPlatform.BEDROCK));
    this.config = configWith(yaml -> yaml.set("bedrock.auto-login", false));

    Player player = player(BEDROCK_UUID, ".Steve");
    service.handleJoin(player);

    waitUntil(() -> authStateRegistry.get(".steve").isPresent());
    assertEquals(
        AuthState.UNAUTHENTICATED_REGISTERED, authStateRegistry.get(".steve").orElseThrow());
    assertTrue(dispatchedEvents.isEmpty());
    assertNull(kicks.get(BEDROCK_UUID) == null ? null : kicks.get(BEDROCK_UUID).get());
  }

  @Test
  void shouldHandleJoinRequiresEnabledConfigIdentityAndBypasses() {
    Player bedrockPlayer = player(BEDROCK_UUID, ".Steve");
    assertTrue(service.shouldHandleJoin(bedrockPlayer, false));

    // Floodgate missing: never handled.
    this.bridge = new UnavailableFloodgateBridge();
    assertFalse(newService().shouldHandleJoin(bedrockPlayer, false));

    // Restore a real bridge: Java player identity is not a Bedrock join.
    this.bridge = new FakeFloodgateBridge(true).withIdentity(BEDROCK_UUID, ".Steve");
    assertFalse(newService().shouldHandleJoin(player(JAVA_UUID, "Steve"), false));

    // Anti-bot challenge requested: captcha must run first, no auto-authentication.
    assertFalse(newService().shouldHandleJoin(bedrockPlayer, true));

    // Password flow bypass disabled: Java flow applies.
    this.config = configWith(yaml -> yaml.set("bedrock.behavior.bypass-password-login", false));
    assertFalse(newService().shouldHandleJoin(bedrockPlayer, false));

    // Captcha dialog bypass disabled: Java flow applies.
    this.config =
        configWith(
            yaml -> {
              yaml.set("bedrock.behavior.bypass-password-login", true);
              yaml.set("bedrock.behavior.bypass-login-dialog", false);
            });
    assertFalse(newService().shouldHandleJoin(bedrockPlayer, false));
  }

  @Test
  void shouldHandleJoinReturnsFalseWithoutIdentity() {
    this.bridge = new FakeFloodgateBridge(true);
    Player player = player(BEDROCK_UUID, ".Steve");
    assertFalse(newService().shouldHandleJoin(player, false));
  }

  private Player player(UUID uuid, String name) {
    AtomicReference<Component> kicked = kicks.computeIfAbsent(uuid, k -> new AtomicReference<>());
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
                  return true;
                case "kick":
                  if (args != null && args.length > 0 && args[0] instanceof Component c) {
                    kicked.set(c);
                  }
                  return null;
                case "sendMessage":
                  return null;
                case "getAddress":
                  return new InetSocketAddress("198.51.100.1", 25565);
                case "hasPermission":
                  return false;
                case "toString":
                  return "Player{name=" + name + ", uuid=" + uuid + "}";
                case "equals":
                  return proxy == args[0];
                case "hashCode":
                  return uuid.hashCode();
                default:
                  return null;
              }
            });
  }

  private static class MutableClock extends Clock {
    private final Instant current;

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

  private static class DirectScheduler implements SchedulerAdapter {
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
    public void cancelAll() {}

    @Override
    public boolean isMainThread() {
      return true;
    }
  }

  private static final class FakeFloodgateBridge implements FloodgateBridge {
    private final boolean available;
    private final Map<UUID, BedrockIdentity> identities = new ConcurrentHashMap<>();

    FakeFloodgateBridge(boolean available) {
      this.available = available;
    }

    FakeFloodgateBridge withIdentity(UUID uuid, String name) {
      identities.put(uuid, new BedrockIdentity(uuid, name, "12345678901"));
      return this;
    }

    @Override
    public boolean isAvailable() {
      return available;
    }

    @Override
    public boolean isFloodgateId(UUID uuid) {
      return available && identities.containsKey(uuid);
    }

    @Override
    public Optional<BedrockIdentity> identity(UUID playerId, String serverName) {
      BedrockIdentity known = identities.get(playerId);
      if (known == null) {
        return Optional.empty();
      }
      String name = serverName != null && !serverName.isBlank() ? serverName : known.name();
      return Optional.of(new BedrockIdentity(playerId, name, known.xuid()));
    }
  }

  private static void waitUntil(BooleanSupplier condition) {
    long deadline = System.currentTimeMillis() + 5000L;
    while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
      try {
        Thread.sleep(10L);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      }
    }
  }
}
