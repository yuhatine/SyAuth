package com.swiftlogin.platform.paper.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.swiftlogin.core.account.NameReservations;
import com.swiftlogin.core.auth.AuthState;
import com.swiftlogin.core.auth.AuthStateRegistry;
import com.swiftlogin.platform.paper.config.SwiftLoginConfig;
import com.swiftlogin.platform.paper.message.MessageCatalog;
import com.swiftlogin.platform.paper.message.MessageService;
import com.swiftlogin.platform.paper.scheduler.SchedulerAdapter;
import com.swiftlogin.platform.paper.scheduler.Task;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PlayerAuthCoordinatorTest {

  private static class MutableClock extends Clock {
    private Instant current;

    MutableClock(Instant start) {
      this.current = start;
    }

    void advanceSeconds(long seconds) {
      this.current = current.plusSeconds(seconds);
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

  private static class DirectSchedulerAdapter implements SchedulerAdapter {
    final List<Runnable> syncTasks = new ArrayList<>();

    @Override
    public Task runSync(Runnable task) {
      syncTasks.add(task);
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
  private DirectSchedulerAdapter scheduler;
  private AuthStateRegistry registry;
  private NameReservations reservations;
  private FailedAttemptTracker failedAttempts;
  private MessageService messageService;
  private SwiftLoginConfig config;
  private Map<UUID, Player> onlinePlayers;

  @BeforeEach
  void setUp() {
    this.clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    this.scheduler = new DirectSchedulerAdapter();
    this.registry = new AuthStateRegistry();
    this.reservations = new NameReservations();
    this.failedAttempts = new FailedAttemptTracker();
    this.onlinePlayers = new ConcurrentHashMap<>();

    Map<String, String> msgs =
        Map.of(
            "prefix", "",
            "prompt.login", "Please login",
            "prompt.register", "Please register",
            "auth.timeout", "Login timed out",
            "auth.too-many-attempts", "Too many attempts");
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
  }

  private Player createMockPlayer(
      UUID uuid,
      String name,
      AtomicBoolean online,
      AtomicReference<Component> kickedReason,
      List<Component> messages) {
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
                  if (args != null && args.length > 0 && args[0] instanceof Component c) {
                    messages.add(c);
                  }
                  return null;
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
  void startSessionAndAuditPromptsAndTimeout() {
    UUID uuid = UUID.randomUUID();
    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    List<Component> messages = new ArrayList<>();

    Player player = createMockPlayer(uuid, "Steve", online, kickedReason, messages);
    onlinePlayers.put(uuid, player);

    PlayerAuthCoordinator coordinator =
        new PlayerAuthCoordinator(
            registry,
            reservations,
            failedAttempts,
            scheduler,
            messageService,
            () -> config,
            clock,
            onlinePlayers::get);

    reservations.reserve("Steve", uuid);
    coordinator.startSession(player, AuthState.UNAUTHENTICATED_REGISTERED);

    assertEquals(Optional.of(AuthState.UNAUTHENTICATED_REGISTERED), registry.get("Steve"));
    assertEquals(1, messages.size()); // Initial prompt sent immediately

    // Advance 11 seconds: reminder prompt should be sent
    clock.advanceSeconds(11);
    coordinator.auditPendingSessions();
    assertEquals(2, messages.size());

    // Advance to 65 seconds total: player should be timed out and kicked
    clock.advanceSeconds(55);
    coordinator.auditPendingSessions();
    assertFalse(online.get());
    assertTrue(kickedReason.get() != null);
    coordinator.shutdown();
  }

  @Test
  void recordFailedAttemptKicksAtMaxThreshold() {
    UUID uuid = UUID.randomUUID();
    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    List<Component> messages = new ArrayList<>();

    Player player = createMockPlayer(uuid, "Alex", online, kickedReason, messages);
    onlinePlayers.put(uuid, player);

    PlayerAuthCoordinator coordinator =
        new PlayerAuthCoordinator(
            registry,
            reservations,
            failedAttempts,
            scheduler,
            messageService,
            () -> config,
            clock,
            onlinePlayers::get);

    for (int i = 1; i <= 4; i++) {
      boolean kicked = coordinator.recordFailedAttempt(player);
      assertFalse(kicked);
      assertTrue(online.get());
    }

    // 5th attempt should trigger kick
    boolean kicked = coordinator.recordFailedAttempt(player);
    assertTrue(kicked);
    assertFalse(online.get());
    assertTrue(kickedReason.get() != null);
    coordinator.shutdown();
  }

  @Test
  void setAuthenticatedRemovesFromPendingSessionsAndFiresHook() {
    UUID uuid = UUID.randomUUID();
    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    List<Component> messages = new ArrayList<>();

    Player player = createMockPlayer(uuid, "Steve", online, kickedReason, messages);
    onlinePlayers.put(uuid, player);

    PlayerAuthCoordinator coordinator =
        new PlayerAuthCoordinator(
            registry,
            reservations,
            failedAttempts,
            scheduler,
            messageService,
            () -> config,
            clock,
            onlinePlayers::get);

    AtomicBoolean hookFired = new AtomicBoolean(false);
    coordinator.setOnAuthenticatedHook(
        ctx -> {
          assertEquals("login", ctx.method());
          assertEquals(player, ctx.player());
          hookFired.set(true);
        });

    coordinator.startSession(player, AuthState.UNAUTHENTICATED_REGISTERED);
    assertTrue(coordinator.pendingSessions().containsKey(uuid));

    coordinator.setAuthenticated(player, "login");
    assertTrue(hookFired.get());
    assertTrue(registry.isAuthenticated("Steve"));
    assertFalse(coordinator.pendingSessions().containsKey(uuid));

    // Audit after timeout duration: authenticated player should not be kicked
    clock.advanceSeconds(100);
    coordinator.auditPendingSessions();
    assertTrue(online.get());
    coordinator.shutdown();
  }

  @Test
  void endSessionClearsAllTrackingAndReleasesReservation() {
    UUID uuid = UUID.randomUUID();
    AtomicBoolean online = new AtomicBoolean(true);
    AtomicReference<Component> kickedReason = new AtomicReference<>();
    List<Component> messages = new ArrayList<>();

    Player player = createMockPlayer(uuid, "Steve", online, kickedReason, messages);
    onlinePlayers.put(uuid, player);

    PlayerAuthCoordinator coordinator =
        new PlayerAuthCoordinator(
            registry,
            reservations,
            failedAttempts,
            scheduler,
            messageService,
            () -> config,
            clock,
            onlinePlayers::get);

    reservations.reserve("Steve", uuid);
    coordinator.startSession(player, AuthState.UNAUTHENTICATED_REGISTERED);
    failedAttempts.incrementAndGet("steve");

    coordinator.endSession(player);

    assertFalse(registry.get("Steve").isPresent());
    assertFalse(reservations.isReserved("Steve"));
    assertEquals(0, failedAttempts.get("steve"));
    assertFalse(coordinator.pendingSessions().containsKey(uuid));
    coordinator.shutdown();
  }
}
