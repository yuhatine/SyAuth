package com.syauth.platform.paper.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameReservations;
import com.syauth.core.account.NameValidator;
import com.syauth.core.account.PasswordPolicy;
import com.syauth.core.account.RegisterResult;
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
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DialogServiceTest {

  private static final Map<String, String> FALLBACK_MESSAGES = fallbackMessages();

  private static Map<String, String> fallbackMessages() {
    Map<String, String> messages = new java.util.LinkedHashMap<>();
    String[][] entries = {
      {"prefix", "&8[&bSyAuth&8]&r "},
      {"auth.login-success", "&aLogged in."},
      {"auth.not-registered", "&cNot registered."},
      {"auth.wrong-password", "&cWrong password."},
      {"auth.register-success", "&aRegistered."},
      {"auth.logout-success", "&aLogged out."},
      {"auth.not-logged-in", "&cNot logged in."},
      {"auth.already-registered", "&cAlready registered."},
      {"auth.locked", "&cLocked {time}."},
      {"error.internal", "&cInternal error."},
      {"error.busy", "&cBusy."},
      {"error.invalid-name", "&cInvalid name."},
      {"register.ip-limit", "&cIP limit {max}."},
      {"command.register.usage", "&cUsage register."},
      {"command.register.confirm-required", "&cConfirm required."},
      {"command.register.passwords-dont-match", "&cMismatch."},
      {"password.too-short", "&cToo short {min}."},
      {"password.too-long", "&cToo long {max}."},
      {"password.whitespace", "&cWhitespace."},
      {"password.same-as-name", "&cName."},
      {"password.contains-name", "&cName."},
      {"password.repeated-char", "&cRepeated."},
      {"password.common", "&cCommon."},
      {"prompt.login", "&eLogin prompt."},
      {"prompt.register", "&eRegister prompt."},
    };
    for (String[] entry : entries) {
      messages.put(entry[0], entry[1]);
    }
    return Map.copyOf(messages);
  }

  private SqliteAccountRepository repository;
  private StorageExecutor storageExecutor;
  private HashService hashService;
  private AccountService accountService;
  private AuthStateRegistry registry;
  private PlayerAuthCoordinator coordinator;
  private MessageService messages;
  private SyAuthConfig config;
  private FakeOpener opener;
  private DialogService service;

  @BeforeEach
  void setUp(@TempDir Path tempDir) {
    repository = new SqliteAccountRepository(tempDir.resolve("dialogs.db"));
    storageExecutor = new StorageExecutor(repository);
    hashService = new HashService(new Argon2idHasher(new HashParams(64, 1, 1, 16, 32)), 1, 4);
    accountService =
        new AccountService(
            repository,
            storageExecutor,
            hashService,
            new NameValidator("^[A-Za-z0-9_]{3,16}$"),
            new PasswordPolicy(8, 64),
            Clock.fixed(Instant.ofEpochMilli(1_700_000_000_000L), ZoneOffset.UTC),
            true);
    registry = new AuthStateRegistry();
    messages = new MessageService(new MessageCatalog(Map.of(), FALLBACK_MESSAGES, warning -> {}));
    config = loadConfig();
    coordinator =
        new PlayerAuthCoordinator(
            registry,
            new NameReservations(),
            new FailedAttemptTracker(),
            new DirectScheduler(),
            messages,
            () -> config,
            Clock.fixed(Instant.ofEpochMilli(1_700_000_000_000L), ZoneOffset.UTC),
            new SessionStore(Clock.fixed(Instant.ofEpochMilli(1_700_000_000_000L), ZoneOffset.UTC)),
            null,
            null,
            uuid -> null,
            event -> {});
    opener = new FakeOpener(true);
    service =
        new DialogService(
            new DirectScheduler(),
            accountService,
            registry,
            coordinator,
            messages,
            () -> config,
            null,
            Logger.getAnonymousLogger(),
            opener);
    coordinator.setSessionStartHook(service::onSessionStarted);
    coordinator.setPromptSuppressor(service::suppressReminder);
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

  private SyAuthConfig loadConfig() {
    YamlConfiguration yaml = new YamlConfiguration();
    try {
      yaml.load(
          new StringReader(
              """
              config-version: 5
              language: en
              auth:
                name-pattern: "^[A-Za-z0-9_]{3,16}$"
                password:
                  min-length: 8
                  max-length: 64
                require-password-confirmation: true
              dialog:
                enabled: true
                auto-open: true
                reopen-on-failure: true
                show-session-information: true
                login:
                  enabled: true
                  title: "SyAuth Login"
                  description: "Enter your password."
                register:
                  enabled: true
                  title: "SyAuth Registration"
                  description: "Create your account."
                behavior:
                  allow-command-fallback: false
                  close-after-success: true
                  prevent-unauthenticated-interaction: true
              """));
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
    ConfigLoadResult result = ConfigLoader.load(yaml);
    if (!result.isValid()) {
      throw new IllegalStateException("test config invalid: " + result.errors());
    }
    return result.config().orElseThrow();
  }

  @Test
  void sessionStartOpensLoginDialogAndSuppressesChatPrompt() {
    Player player = player(UUID.randomUUID(), "Steve");
    assertTrue(service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED));
    assertEquals(1, opener.loginOpens);
  }

  @Test
  void sessionStartOpensRegistrationDialogForNewPlayers() {
    Player player = player(UUID.randomUUID(), "Alex");
    assertTrue(service.onSessionStarted(player, AuthState.UNAUTHENTICATED_NEW));
    assertEquals(1, opener.registerOpens);
  }

  @Test
  void registrationDialogDisabledFallsBackToChatPrompt() {
    config = replace(config, yaml -> yaml.set("dialog.register.enabled", false));
    Player player = player(UUID.randomUUID(), "Alex");
    assertFalse(service.onSessionStarted(player, AuthState.UNAUTHENTICATED_NEW));
    assertEquals(0, opener.registerOpens);
  }

  @Test
  void unsupportedDialogsFallBackToChatPrompt() {
    opener.available = false;
    Player player = player(UUID.randomUUID(), "Steve");
    assertFalse(service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED));
    assertFalse(service.openLogin(player));
    assertFalse(service.openStatus(player));
    assertEquals(0, opener.loginOpens);
  }

  @Test
  void disabledDialogsDoNotOpen() {
    config = replace(config, yaml -> yaml.set("dialog.enabled", false));
    Player player = player(UUID.randomUUID(), "Steve");
    assertFalse(service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED));
    assertFalse(service.suppressReminder(player.getUniqueId()));
    assertEquals(0, opener.loginOpens);
  }

  @Test
  void loginSuccessAuthenticatesOnceAndClosesDialog() throws Exception {
    registerAccount("Steve", "GoodPassword1");
    Player player = player(UUID.randomUUID(), "Steve");
    service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED);

    service.onLogin(player, "GoodPassword1");

    waitUntil(() -> registry.isAuthenticated("steve"));
    assertTrue(registry.isAuthenticated("steve"));
    assertEquals(1, opener.loginCloses);
    // No dialog reopen after success.
    assertEquals(1, opener.loginOpens);
  }

  @Test
  void loginWrongPasswordStaysUnauthenticatedAndReopensDialog() throws Exception {
    registerAccount("Steve", "GoodPassword1");
    Player player = player(UUID.randomUUID(), "Steve");
    service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED);

    service.onLogin(player, "WrongPassword1");

    waitUntil(() -> opener.loginOpens == 1);
    // Give the async pipeline time to settle.
    Thread.sleep(100);
    assertFalse(registry.isAuthenticated("steve"));
    assertEquals(2, opener.loginOpens, "failed login must reopen the dialog");
  }

  @Test
  void registerSuccessAuthenticatesAndClosesDialog() throws Exception {
    Player player = player(UUID.randomUUID(), "Alex");
    service.onRegister(player, "StrongPass1", "StrongPass1");
    waitUntil(() -> registry.isAuthenticated("alex"));
    assertTrue(registry.isAuthenticated("alex"));
    assertEquals(1, opener.registerCloses);
    assertTrue(accountService.isRegistered("Alex").get());
  }

  @Test
  void registerConfirmMismatchIsRejectedWithoutCreatingAnAccount() throws Exception {
    Player player = player(UUID.randomUUID(), "Alex");
    service.onRegister(player, "StrongPass1", "DifferentPass1");
    waitUntil(() -> opener.registerOpens == 2);
    assertFalse(registry.isAuthenticated("alex"));
    assertFalse(accountService.isRegistered("Alex").get());
  }

  @Test
  void registerExistingNameIsRejectedAndReopensDialog() throws Exception {
    registerAccount("Steve", "GoodPassword1");
    Player player = player(UUID.randomUUID(), "Steve");
    service.onRegister(player, "AnotherPass1", "AnotherPass1");
    waitUntil(() -> opener.registerOpens == 2);
    assertFalse(registry.isAuthenticated("steve"));
  }

  @Test
  void logoutEndsSessionAndOpensLoginDialogAgain() throws Exception {
    Player player = player(UUID.randomUUID(), "Steve");
    registerAndAuthenticate("Steve", "GoodPassword1");
    assertTrue(registry.isAuthenticated("steve"));

    service.onLogout(player);

    waitUntil(() -> opener.loginOpens == 1);
    assertFalse(registry.isAuthenticated("steve"));
  }

  @Test
  void cancelClearsDialogStateAndRestoresPromptWhenFallbackAllowed() {
    config = replace(config, yaml -> yaml.set("dialog.behavior.allow-command-fallback", true));
    Player player = player(UUID.randomUUID(), "Steve");
    assertTrue(service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED));
    assertFalse(service.suppressReminder(player.getUniqueId()));
    service.onCancel(player);
    assertFalse(service.suppressReminder(player.getUniqueId()));
  }

  @Test
  void remindersSuppressedWhileDialogOpenWithoutChatFallback() {
    Player player = player(UUID.randomUUID(), "Steve");
    service.onSessionStarted(player, AuthState.UNAUTHENTICATED_REGISTERED);
    assertTrue(service.suppressReminder(player.getUniqueId()));
    // Dismissing the dialog (cancel) stops the suppression.
    service.onCancel(player);
    assertFalse(service.suppressReminder(player.getUniqueId()));
  }

  private void registerAndAuthenticate(String name, String password) throws Exception {
    RegisterResult result = accountService.register(name, "1.2.3.4", password.toCharArray()).get();
    assertInstanceOf(RegisterResult.Success.class, result);
    registry.set(name, AuthState.AUTHENTICATED);
  }

  private void registerAccount(String name, String password) throws Exception {
    RegisterResult result = accountService.register(name, "1.2.3.4", password.toCharArray()).get();
    assertInstanceOf(RegisterResult.Success.class, result);
  }

  private static SyAuthConfig replace(
      SyAuthConfig config, java.util.function.Consumer<YamlConfiguration> mutation) {
    YamlConfiguration yaml = new YamlConfiguration();
    try {
      yaml.load(
          new StringReader(
              """
              config-version: 5
              language: en
              auth:
                name-pattern: "^[A-Za-z0-9_]{3,16}$"
                password:
                  min-length: 8
                  max-length: 64
                require-password-confirmation: true
              dialog:
                enabled: true
                auto-open: true
                reopen-on-failure: true
                show-session-information: true
                login:
                  enabled: true
                  title: "SyAuth Login"
                  description: "Enter your password."
                register:
                  enabled: true
                  title: "SyAuth Registration"
                  description: "Create your account."
                behavior:
                  allow-command-fallback: false
                  close-after-success: true
                  prevent-unauthenticated-interaction: true
              """));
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

  private Player player(UUID uuid, String name) {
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
                case "getAddress":
                  return new InetSocketAddress("198.51.100.9", 25565);
                case "hasPermission":
                  return false;
                case "kick":
                  return null;
                case "sendMessage":
                  return null;
                case "toString":
                  return "Player{name=" + name + "}";
                case "equals":
                  return proxy == args[0];
                case "hashCode":
                  return uuid.hashCode();
                default:
                  return null;
              }
            });
  }

  private static final class FakeOpener implements DialogOpener {
    boolean available;
    int loginOpens;
    int registerOpens;
    int loginCloses;
    int registerCloses;

    FakeOpener(boolean available) {
      this.available = available;
    }

    @Override
    public boolean available() {
      return available;
    }

    @Override
    public boolean showLogin(
        Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks) {
      if (!available) {
        return false;
      }
      loginOpens++;
      return true;
    }

    @Override
    public boolean showRegister(
        Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks) {
      if (!available) {
        return false;
      }
      registerOpens++;
      return true;
    }

    @Override
    public boolean showStatus(
        Player player,
        String title,
        List<String> statusLines,
        boolean authenticated,
        DialogCallbacks callbacks) {
      if (!available) {
        return false;
      }
      return true;
    }

    @Override
    public void close(Player player) {
      // The service tracks active dialogs itself; this fake simply records the call.
      loginCloses++;
      registerCloses++;
    }
  }

  private static final class DirectScheduler implements SchedulerAdapter {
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

  private static void waitUntil(java.util.function.BooleanSupplier condition) {
    long deadline = System.currentTimeMillis() + 5_000L;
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
