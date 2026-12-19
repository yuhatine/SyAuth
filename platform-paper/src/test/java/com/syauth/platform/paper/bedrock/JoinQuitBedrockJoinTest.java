package com.syauth.platform.paper.bedrock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.api.event.AuthMethod;
import com.syauth.api.event.PlayerAuthenticatedEvent;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameReservations;
import com.syauth.core.account.NameValidator;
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
import com.syauth.platform.paper.auth.PreLoginCache;
import com.syauth.platform.paper.config.ConfigLoader;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.listener.JoinQuitListener;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JoinQuitBedrockJoinTest {

  private static final UUID BEDROCK_UUID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
  private static final UUID JAVA_UUID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

  private SqliteAccountRepository repository;
  private StorageExecutor storageExecutor;
  private HashService hashService;
  private AuthStateRegistry registry;
  private PreLoginCache preLoginCache;
  private JoinQuitListener listener;
  private final List<PlayerAuthenticatedEvent> events = new CopyOnWriteArrayList<>();

  @BeforeEach
  void setUp(@TempDir Path tempDir) {
    Clock clock = Clock.fixed(Instant.ofEpochMilli(1700000000000L), ZoneOffset.UTC);
    repository = new SqliteAccountRepository(tempDir.resolve("join.db"));
    storageExecutor = new StorageExecutor(repository);
    hashService = new HashService(new Argon2idHasher(new HashParams(64, 1, 1, 16, 32)), 1, 4);
    AccountService accountService =
        new AccountService(
            repository,
            storageExecutor,
            hashService,
            new NameValidator("^[A-Za-z0-9_]{3,16}$"),
            new PasswordPolicy(8, 64),
            clock,
            true);

    YamlConfiguration yaml = new YamlConfiguration();
    try {
      yaml.load(
          new StringReader(
              """
              config-version: 4
              language: en
              auth:
                name-pattern: "^[A-Za-z0-9_]{3,16}$"
                password:
                  min-length: 8
                  max-length: 64
              """));
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
    SyAuthConfig config = ConfigLoader.load(yaml).config().orElseThrow();

    registry = new AuthStateRegistry();
    preLoginCache = new PreLoginCache(clock);
    MessageService messageService =
        new MessageService(
            new MessageCatalog(
                Map.of(),
                Map.of(
                    "prefix", "",
                    "bedrock.auto-login", "auto-login",
                    "bedrock.auto-register", "auto-register",
                    "bedrock.name-collision", "collision",
                    "error.session-lost", "session-lost",
                    "error.unavailable", "unavailable",
                    "error.busy", "busy",
                    "prompt.login", "login",
                    "prompt.register", "register",
                    "register.ip-limit", "limit"),
                warning -> {}));
    PlayerAuthCoordinator coordinator =
        new PlayerAuthCoordinator(
            registry,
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
            events::add);

    FloodgateBridge bridge =
        new FloodgateBridge() {
          @Override
          public boolean isAvailable() {
            return true;
          }

          @Override
          public boolean isFloodgateId(UUID uuid) {
            return BEDROCK_UUID.equals(uuid);
          }

          @Override
          public Optional<BedrockIdentity> identity(UUID playerId, String serverName) {
            if (BEDROCK_UUID.equals(playerId)) {
              return Optional.of(new BedrockIdentity(playerId, serverName, "1000000000000001"));
            }
            return Optional.empty();
          }
        };
    BedrockAuthService bedrockService =
        new BedrockAuthService(
            bridge,
            () -> config,
            accountService,
            coordinator,
            messageService,
            new DirectScheduler(),
            null,
            Logger.getAnonymousLogger());
    listener =
        new JoinQuitListener(
            preLoginCache,
            coordinator,
            messageService,
            null,
            () -> config,
            new DirectScheduler(),
            bedrockService);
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

  private static final class KickState {
    final AtomicReference<Component> kicked = new AtomicReference<>();
  }

  private Player player(UUID uuid, String name, KickState kickState) {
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
                    kickState.kicked.set(c);
                  }
                  return null;
                case "sendMessage":
                  return null;
                case "getAddress":
                  return new InetSocketAddress("198.51.100.7", 25565);
                case "hasPermission":
                  return false;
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
  void verifiedBedrockJoinAuthenticatesOnceAndConsumesPreLoginSession() {
    KickState kickState = new KickState();
    Player player = player(BEDROCK_UUID, ".Alex", kickState);
    preLoginCache.put(BEDROCK_UUID, ".Alex", false, Optional.empty(), false);

    listener.onPlayerJoin(new PlayerJoinEvent(player, (Component) null));

    waitUntil(() -> registry.isAuthenticated(".alex"));
    assertTrue(registry.isAuthenticated(".alex"));
    assertEquals(1, events.size());
    assertEquals(AuthMethod.BEDROCK_AUTO_REGISTER, events.get(0).getMethod());
    assertNull(kickState.kicked.get());
    assertTrue(
        preLoginCache.get(BEDROCK_UUID).isEmpty(), "pre-login session must be consumed once");
  }

  @Test
  void javaJoinStillUsesNormalPromptFlow() {
    KickState kickState = new KickState();
    Player player = player(JAVA_UUID, "Alex", kickState);
    preLoginCache.put(JAVA_UUID, "Alex", false, Optional.empty(), false);

    listener.onPlayerJoin(new PlayerJoinEvent(player, (Component) null));

    assertEquals(AuthState.UNAUTHENTICATED_NEW, registry.get("alex").orElseThrow());
    assertFalse(registry.isAuthenticated("alex"));
    assertTrue(events.isEmpty());
    assertNull(kickState.kicked.get());
  }

  private static void waitUntil(java.util.function.BooleanSupplier condition) {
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
}
