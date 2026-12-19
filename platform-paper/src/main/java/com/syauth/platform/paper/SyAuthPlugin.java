package com.syauth.platform.paper;

import com.syauth.api.SyAuthApi;
import com.syauth.api.SyAuthProvider;
import com.syauth.api.event.PlayerAuthenticatedEvent;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameReservations;
import com.syauth.core.account.NameValidator;
import com.syauth.core.account.PasswordBlacklist;
import com.syauth.core.account.PasswordPolicy;
import com.syauth.core.antibot.AssessmentStore;
import com.syauth.core.antibot.ChallengeHistory;
import com.syauth.core.antibot.JoinRateTracker;
import com.syauth.core.antibot.NameSeriesTracker;
import com.syauth.core.audit.AuditService;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.auth.SessionService;
import com.syauth.core.auth.SessionStore;
import com.syauth.core.crypto.Argon2idHasher;
import com.syauth.core.crypto.HashParams;
import com.syauth.core.crypto.HashService;
import com.syauth.core.net.IpListLoader;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.DatabaseFactory;
import com.syauth.core.storage.StorageExecutor;
import com.syauth.core.storage.StorageHandle;
import com.syauth.platform.paper.antibot.AntiBotService;
import com.syauth.platform.paper.api.SyAuthApiImpl;
import com.syauth.platform.paper.auth.FailedAttemptTracker;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.auth.PreLoginCache;
import com.syauth.platform.paper.auth.VelocityMessageBridge;
import com.syauth.platform.paper.bedrock.BedrockAuthService;
import com.syauth.platform.paper.bedrock.FloodgateBridge;
import com.syauth.platform.paper.bedrock.FloodgateBridgeFactory;
import com.syauth.platform.paper.command.AdminCommand;
import com.syauth.platform.paper.command.CaptchaCommand;
import com.syauth.platform.paper.command.ChangePasswordCommand;
import com.syauth.platform.paper.command.LoginCommand;
import com.syauth.platform.paper.command.LogoutCommand;
import com.syauth.platform.paper.command.RegisterCommand;
import com.syauth.platform.paper.command.UnregisterCommand;
import com.syauth.platform.paper.config.ConfigLoadResult;
import com.syauth.platform.paper.config.ConfigLoader;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.dialog.DialogService;
import com.syauth.platform.paper.dialog.DialogSupport;
import com.syauth.platform.paper.guard.FailClosedGuard;
import com.syauth.platform.paper.guard.RuntimeRequirements;
import com.syauth.platform.paper.listener.CommandGate;
import com.syauth.platform.paper.listener.JoinQuitListener;
import com.syauth.platform.paper.listener.PreLoginListener;
import com.syauth.platform.paper.listener.RestrictionListener;
import com.syauth.platform.paper.logging.CommandLogFilter;
import com.syauth.platform.paper.message.MessageCatalog;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.BukkitSchedulerAdapter;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class SyAuthPlugin extends JavaPlugin {

  private SyAuthApi api;

  private SchedulerAdapter schedulerAdapter;
  private SyAuthConfig config;
  private ConfigLoadResult configLoadResult;
  private MessageCatalog messageCatalog;
  private MessageService messageService;
  private AuthStateRegistry authStateRegistry;
  private CommandGate commandGate;
  private RestrictionListener restrictionListener;
  private AccountRepository accountRepository;
  private StorageHandle storageHandle;
  private SessionService sessionService;
  private NetworkSessionManager sessionManager;
  private VelocityMessageBridge velocityMessageBridge;
  private DialogService dialogService;
  private StorageExecutor storageExecutor;
  private HashService hashService;
  private AccountService accountService;
  private FailedAttemptTracker failedAttemptTracker;
  private NameReservations nameReservations;
  private PreLoginCache preLoginCache;
  private PreLoginListener preLoginListener;
  private JoinQuitListener joinQuitListener;
  private PlayerAuthCoordinator coordinator;
  private CommandLogFilter commandLogFilter;
  private Clock clock;
  private AuditService auditService;
  private AntiBotService antiBotService;
  private BedrockAuthService bedrockAuthService;
  private Set<String> passwordBlacklist = Set.of();
  private boolean guardInstalled;

  @Override
  public void onEnable() {
    ServerInfo serverInfo = ServerInfo.detect(Bukkit.getBukkitVersion());
    if (!serverInfo.paper()) {
      getLogger()
          .severe(
              "SyAuth requires a Paper server (or Paper fork). Spigot and CraftBukkit are not supported. Disabling plugin.");
      getServer().getPluginManager().disablePlugin(this);
      return;
    }

    this.schedulerAdapter = new BukkitSchedulerAdapter(this);

    try {
      List<String> missingClasses = RuntimeRequirements.check(getLogger());
      if (!missingClasses.isEmpty()) {
        installFailClosedGuard(
            "Missing required runtime classes: " + String.join(", ", missingClasses));
        return;
      }

      copyBundledLanguageFiles();
      copyBundledAntiBotFiles();

      saveDefaultConfig();

      File langDir = new File(getDataFolder(), "lang");
      Predicate<String> languageExists =
          lang -> {
            File file = new File(langDir, lang + ".yml");
            return file.exists() || getResource("lang/" + lang + ".yml") != null;
          };

      this.configLoadResult = ConfigLoader.load(getConfig(), languageExists);
      for (String warning : configLoadResult.warnings()) {
        getLogger().warning(warning);
      }

      if (!configLoadResult.isValid()) {
        for (String error : configLoadResult.errors()) {
          getLogger().severe("Config validation error: " + error);
        }
        installFailClosedGuard(
            "Invalid configuration (" + configLoadResult.errors().size() + " errors)");
        return;
      }

      this.config = configLoadResult.config().orElse(null);

      String activeLanguage = config != null ? config.language() : ConfigLoader.DEFAULT_LANGUAGE;
      this.messageCatalog =
          MessageCatalog.load(langDir, activeLanguage, this::getResource, getLogger()::warning);
      this.messageService = new MessageService(messageCatalog);

      // Core authentication state & restriction initialization
      this.clock = Clock.systemUTC();
      this.authStateRegistry = new AuthStateRegistry();
      this.commandGate =
          new CommandGate(config != null ? config.auth().extraAllowedCommands() : List.of());

      // Storage, hashing, and core account service initialization
      this.storageHandle =
          DatabaseFactory.open(
              config.storage().toDatabaseConfig(getDataFolder().toPath()), getLogger());
      this.accountRepository = storageHandle.accountRepository();
      this.storageExecutor = new StorageExecutor(accountRepository);
      this.sessionService =
          new SessionService(
              storageHandle.sessionRepository(), storageExecutor, clock, getLogger());
      getLogger()
          .info(
              "Storage backend: "
                  + storageHandle.type()
                  + " (schema initialized"
                  + (config.storage().isMysql()
                      ? ", pool of " + config.storage().mysql().pool().maximumPoolSize() + ")"
                      : ")"));
      this.auditService =
          new AuditService(
              accountRepository,
              storageExecutor,
              clock,
              config.audit().enabled(),
              config.privacy().storeIp(),
              getLogger());

      int memoryKib = config.hashing().memoryKib();
      int iterations = config.hashing().iterations();
      int parallelism = config.hashing().parallelism();
      int configuredThreads = config.hashing().threads();
      int queueSize = config.hashing().queueSize();
      HashParams hashParams = new HashParams(memoryKib, iterations, parallelism, 16, 32);
      Argon2idHasher hasher = new Argon2idHasher(hashParams);
      this.hashService = new HashService(hasher, configuredThreads, queueSize);

      Set<String> blacklist = Set.of();
      if (config.auth().password().blacklist()) {
        try (InputStream in =
            PasswordBlacklist.class.getResourceAsStream("/passwords/10k-most-common.txt")) {
          InputStream effectiveIn = in;
          if (effectiveIn == null) {
            effectiveIn = PasswordBlacklist.class.getResourceAsStream("/10k-most-common.txt");
          }
          if (effectiveIn == null) {
            installFailClosedGuard("Password blacklist resource not found");
            return;
          }
          blacklist = PasswordBlacklist.load(effectiveIn);
        } catch (IOException e) {
          installFailClosedGuard("Failed to load password blacklist: " + e.getMessage());
          return;
        }
      }
      this.passwordBlacklist = blacklist;

      NameValidator nameValidator = new NameValidator(config.auth().namePattern());
      PasswordPolicy passwordPolicy =
          new PasswordPolicy(
              config.auth().password().minLength(),
              config.auth().password().maxLength(),
              config.auth().password().rejectNameSubstring(),
              config.auth().password().blacklist(),
              blacklist);
      this.accountService =
          new AccountService(
              accountRepository,
              storageExecutor,
              hashService,
              nameValidator,
              passwordPolicy,
              clock,
              config.privacy().storeIp());

      // Command log filtering for password confidentiality
      this.commandLogFilter = CommandLogFilter.install();

      this.failedAttemptTracker = new FailedAttemptTracker();
      this.nameReservations = new NameReservations();
      this.preLoginCache = new PreLoginCache(clock);

      this.coordinator =
          new PlayerAuthCoordinator(
              authStateRegistry,
              nameReservations,
              failedAttemptTracker,
              schedulerAdapter,
              messageService,
              () -> this.config,
              clock,
              new SessionStore(clock),
              null,
              auditService,
              Bukkit::getPlayer,
              event -> {
                try {
                  Bukkit.getPluginManager().callEvent(event);
                } catch (Throwable ignored) {
                }
              });

      // Anti-bot service initialization
      IpListLoader allowlistLoader =
          new IpListLoader(
              new File(getDataFolder(), config.antiBot().lists().allowlistFile()).toPath(),
              getLogger());
      IpListLoader greylistLoader =
          new IpListLoader(
              new File(getDataFolder(), config.antiBot().lists().greylistFile()).toPath(),
              getLogger());
      IpListLoader blocklistLoader =
          new IpListLoader(
              new File(getDataFolder(), config.antiBot().lists().blocklistFile()).toPath(),
              getLogger());

      JoinRateTracker joinRateTracker = new JoinRateTracker(clock);
      NameSeriesTracker nameSeriesTracker = new NameSeriesTracker(clock);
      ChallengeHistory challengeHistory = new ChallengeHistory(clock);
      AssessmentStore assessmentStore = new AssessmentStore();

      this.antiBotService =
          new AntiBotService(
              clock,
              () -> this.config,
              joinRateTracker,
              nameSeriesTracker,
              challengeHistory,
              assessmentStore,
              null,
              allowlistLoader,
              greylistLoader,
              blocklistLoader,
              auditService,
              getLogger(),
              messageService);

      this.restrictionListener =
          new RestrictionListener(
              authStateRegistry,
              commandGate,
              messageService,
              schedulerAdapter,
              clock,
              antiBotService);
      getServer().getPluginManager().registerEvents(restrictionListener, this);

      FloodgateBridge floodgateBridge = FloodgateBridgeFactory.create(getLogger());
      this.bedrockAuthService =
          new BedrockAuthService(
              floodgateBridge,
              () -> this.config,
              accountService,
              coordinator,
              messageService,
              schedulerAdapter,
              auditService,
              getLogger());
      logBedrockStatus();

      this.sessionManager =
          new NetworkSessionManager(
              sessionService,
              accountService,
              () -> this.config,
              coordinator,
              schedulerAdapter,
              this,
              clock,
              authStateRegistry,
              auditService,
              getLogger());
      getServer().getPluginManager().registerEvents(new SessionAuthListener(), this);
      this.dialogService =
          new DialogService(
              schedulerAdapter,
              accountService,
              authStateRegistry,
              coordinator,
              messageService,
              () -> this.config,
              sessionManager,
              getLogger(),
              DialogSupport.NATIVE);
      coordinator.setSessionStartHook(dialogService::onSessionStarted);
      coordinator.setPromptSuppressor(dialogService::suppressReminder);
      if (dialogService.isEnabled()) {
        if (dialogService.isSupported()) {
          getLogger().info("Native authentication dialogs enabled (Paper Dialog API detected).");
        } else {
          getLogger()
              .info(
                  "Native Dialog API unavailable on this Paper version; authentication uses chat"
                      + " prompts and commands.");
        }
      }
      this.velocityMessageBridge =
          new VelocityMessageBridge(
              this, () -> this.config != null ? this.config.network().sharedSecret() : "");
      velocityMessageBridge.registerChannel();
      sessionManager.setNetworkMessageBridge(velocityMessageBridge);
      if (bedrockAuthService != null) {
        bedrockAuthService.setNetworkSessionManager(sessionManager);
      }

      this.preLoginListener =
          new PreLoginListener(
              accountService,
              nameReservations,
              preLoginCache,
              messageService,
              () -> this.config,
              coordinator.throttle(),
              auditService,
              antiBotService,
              getLogger(),
              bedrockAuthService::isVerifiedAtPreLogin,
              sessionManager);
      getServer().getPluginManager().registerEvents(preLoginListener, this);

      this.joinQuitListener =
          new JoinQuitListener(
              preLoginCache,
              coordinator,
              messageService,
              antiBotService,
              () -> this.config,
              schedulerAdapter,
              bedrockAuthService,
              sessionManager);
      getServer().getPluginManager().registerEvents(joinQuitListener, this);

      // Register player and admin commands
      RegisterCommand regCmd =
          new RegisterCommand(
              accountService,
              authStateRegistry,
              coordinator,
              schedulerAdapter,
              messageService,
              () -> this.config,
              antiBotService);
      getCommand("register").setExecutor(regCmd);
      getCommand("register").setTabCompleter(regCmd);

      LoginCommand loginCmd =
          new LoginCommand(
              accountService,
              authStateRegistry,
              coordinator,
              schedulerAdapter,
              messageService,
              antiBotService);
      getCommand("login").setExecutor(loginCmd);
      getCommand("login").setTabCompleter(loginCmd);

      LogoutCommand logoutCmd =
          new LogoutCommand(authStateRegistry, coordinator, messageService, sessionManager);
      getCommand("logout").setExecutor(logoutCmd);
      getCommand("logout").setTabCompleter(logoutCmd);

      ChangePasswordCommand changeCmd =
          new ChangePasswordCommand(
              accountService,
              authStateRegistry,
              coordinator,
              schedulerAdapter,
              messageService,
              () -> this.config,
              sessionManager);
      getCommand("changepassword").setExecutor(changeCmd);
      getCommand("changepassword").setTabCompleter(changeCmd);

      UnregisterCommand unregCmd =
          new UnregisterCommand(
              accountService, authStateRegistry, coordinator, schedulerAdapter, messageService);
      getCommand("unregister").setExecutor(unregCmd);
      getCommand("unregister").setTabCompleter(unregCmd);

      CaptchaCommand captchaCmd =
          new CaptchaCommand(
              authStateRegistry, coordinator, antiBotService, messageService, () -> this.config);
      getCommand("captcha").setExecutor(captchaCmd);
      getCommand("captcha").setTabCompleter(captchaCmd);

      AdminCommand adminCmd =
          new AdminCommand(
              accountService,
              coordinator,
              schedulerAdapter,
              messageService,
              () -> this.config,
              this::reloadConfiguration,
              antiBotService,
              sessionManager,
              getDataFolder().toPath(),
              dialogService);
      getCommand("syauth").setExecutor(adminCmd);
      getCommand("syauth").setTabCompleter(adminCmd);

      // Periodic expired challenge sweep on main thread (every 1 second)
      schedulerAdapter.runSyncTimer(
          () -> {
            if (antiBotService != null) {
              antiBotService.sweepExpiredChallenges(coordinator, messageService);
            }
          },
          20L,
          20L);

      // Periodic session, throttle, and anti-bot purge task (every 60 seconds)
      schedulerAdapter.runAsyncTimer(
          () -> {
            coordinator.sessionStore().purgeExpired();
            coordinator.throttle().purgeExpired();
            if (antiBotService != null) {
              antiBotService.purgeExpired();
            }
            if (sessionManager != null) {
              sessionManager.revalidateOnlinePlayers();
              sessionManager.purgeExpiredSessions();
            }
          },
          1200L,
          1200L);

      // Periodic audit log flusher (every 2 seconds)
      schedulerAdapter.runAsyncTimer(auditService::flushBatch, 40L, 40L);

      // Audit retention purge (once after startup, then every 24 hours)
      long oneDayTicks = 24L * 60L * 60L * 20L;
      schedulerAdapter.runAsyncTimer(
          () -> auditService.purgeOldLogs(config.audit().retentionDays()), 200L, oneDayTicks);

      // Register public API
      this.api = new SyAuthApiImpl(authStateRegistry, accountService);
      SyAuthProvider.register(api);
      getServer().getServicesManager().register(SyAuthApi.class, api, this, ServicePriority.Normal);

      // Kick any players already online (e.g. after /reload or plugin manager)
      int onlineCount = getServer().getOnlinePlayers().size();
      if (onlineCount > 0) {
        Component reloadKickMessage = messageService.render("error.reload");
        for (Player onlinePlayer : getServer().getOnlinePlayers()) {
          onlinePlayer.kick(reloadKickMessage);
        }
        getLogger().warning("Kicked " + onlineCount + " online player(s) during plugin startup.");
      }

      // Startup complete
      getLogger()
          .info(
              "SyAuth "
                  + getDescription().getVersion()
                  + " enabled on "
                  + Bukkit.getVersion()
                  + ", Java "
                  + serverInfo.javaFeatureVersion());

    } catch (Throwable t) {
      getLogger().log(Level.SEVERE, "Failed to initialize SyAuth. Entering fail-closed mode.", t);
      installFailClosedGuard("Unexpected initialization failure: " + t.getMessage());
    }
  }

  @Override
  public void onDisable() {
    SyAuthProvider.unregister();
    try {
      getServer().getServicesManager().unregisterAll(this);
    } catch (Throwable ignored) {
    }
    if (commandLogFilter != null) {
      CommandLogFilter.uninstall(commandLogFilter);
      commandLogFilter = null;
    }
    if (coordinator != null) {
      coordinator.shutdown();
    }
    if (schedulerAdapter != null) {
      schedulerAdapter.cancelAll();
    }
    if (hashService != null) {
      hashService.close();
    }
    if (auditService != null) {
      auditService.flushRemaining(5000);
    }
    if (velocityMessageBridge != null) {
      velocityMessageBridge.unregisterChannel();
    }
    if (storageExecutor != null) {
      storageExecutor.close();
    }
    if (storageHandle != null) {
      storageHandle.close();
    }
    if (nameReservations != null) {
      nameReservations.clear();
    }
    if (preLoginCache != null) {
      preLoginCache.clear();
    }
  }

  public void reloadConfiguration(CommandSender sender) {
    reloadConfig();
    File langDir = new File(getDataFolder(), "lang");
    Predicate<String> languageExists =
        lang -> {
          File file = new File(langDir, lang + ".yml");
          return file.exists() || getResource("lang/" + lang + ".yml") != null;
        };

    ConfigLoadResult loadResult = ConfigLoader.load(getConfig(), languageExists);
    if (!loadResult.isValid()) {
      for (String err : loadResult.errors()) {
        sender.sendMessage("§cConfig error: " + err);
      }
      return;
    }

    SyAuthConfig previousConfig = this.config;
    SyAuthConfig newConfig = loadResult.config().orElse(null);
    if (newConfig == null) {
      sender.sendMessage("§cFailed to load configuration.");
      return;
    }

    List<String> restartNeeded = new ArrayList<>();
    if (previousConfig != null) {
      if (!previousConfig.hashing().equals(newConfig.hashing())) {
        restartNeeded.add("hashing");
      }
      if (!previousConfig.storage().equals(newConfig.storage())) {
        restartNeeded.add("storage");
      }
      if (!previousConfig.privacy().equals(newConfig.privacy())) {
        restartNeeded.add("privacy");
      }
      if (!previousConfig.audit().equals(newConfig.audit())) {
        restartNeeded.add("audit");
      }
    }

    this.config = newConfig;
    this.configLoadResult = loadResult;
    logBedrockStatus();
    this.messageCatalog =
        MessageCatalog.load(langDir, newConfig.language(), this::getResource, getLogger()::warning);
    this.messageService = new MessageService(messageCatalog);

    this.commandGate = new CommandGate(newConfig.auth().extraAllowedCommands());
    if (restrictionListener != null) {
      restrictionListener.updateCommandGate(commandGate);
    }
    if (coordinator != null && coordinator.throttle() != null) {
      coordinator.throttle().updateRules(newConfig.bruteForce().toRules());
    }
    if (accountService != null) {
      PasswordPolicy newPolicy =
          new PasswordPolicy(
              newConfig.auth().password().minLength(),
              newConfig.auth().password().maxLength(),
              newConfig.auth().password().rejectNameSubstring(),
              newConfig.auth().password().blacklist(),
              this.passwordBlacklist);
      accountService.updatePasswordPolicy(newPolicy);
    }
    if (antiBotService != null) {
      List<String> listErrors = antiBotService.reloadListsWithErrors();
      for (String err : listErrors) {
        sender.sendMessage("§e[Anti-Bot list warning] " + err);
      }
    }

    messageService.send(sender, "admin.reload-success");
    if (!restartNeeded.isEmpty()) {
      messageService.send(
          sender,
          "admin.reload-restart-needed",
          Map.of("sections", String.join(", ", restartNeeded)));
    }
  }

  private void installFailClosedGuard(String reason) {
    if (guardInstalled) {
      return;
    }
    guardInstalled = true;
    SyAuthProvider.unregister();
    try {
      getServer().getServicesManager().unregisterAll(this);
    } catch (Throwable ignored) {
    }
    getLogger()
        .severe("SyAuth is operating in FAIL-CLOSED guard mode. All logins will be refused.");
    getLogger().severe("Guard reason: " + reason);

    FailClosedGuard guard = new FailClosedGuard(messageService);
    getServer().getPluginManager().registerEvents(guard, this);

    if (schedulerAdapter != null) {
      schedulerAdapter.runSync(
          () -> {
            Component kickMessage = guard.getUnavailableMessage();
            for (Player player : getServer().getOnlinePlayers()) {
              player.kick(kickMessage);
            }
          });
    }
  }

  private void logBedrockStatus() {
    if (bedrockAuthService == null) {
      return;
    }
    boolean enabled = config != null && config.bedrock().enabled();
    if (!enabled) {
      getLogger().info("Bedrock auto-authentication is disabled (bedrock.enabled=false).");
      return;
    }
    if (bedrockAuthService.isAvailable()) {
      getLogger().info("Bedrock authentication enabled (Floodgate API detected).");
    } else {
      getLogger()
          .warning(
              "Floodgate is not installed. Bedrock auto-authentication is disabled; Java password"
                  + " authentication continues to work normally.");
    }
  }

  private void copyBundledLanguageFiles() {
    File langDir = new File(getDataFolder(), "lang");
    if (!langDir.exists() && !langDir.mkdirs()) {
      getLogger().warning("Failed to create language directory: " + langDir.getPath());
    }
    copyIfAbsent("lang/en.yml", new File(langDir, "en.yml"));
    copyIfAbsent("lang/id.yml", new File(langDir, "id.yml"));
  }

  private void copyBundledAntiBotFiles() {
    File antiBotDir = new File(getDataFolder(), "anti-bot");
    if (!antiBotDir.exists() && !antiBotDir.mkdirs()) {
      getLogger().warning("Failed to create anti-bot directory: " + antiBotDir.getPath());
    }
    copyIfAbsent("anti-bot/allowlist.txt", new File(antiBotDir, "allowlist.txt"));
    copyIfAbsent("anti-bot/greylist.txt", new File(antiBotDir, "greylist.txt"));
    copyIfAbsent("anti-bot/blocklist.txt", new File(antiBotDir, "blocklist.txt"));
  }

  private void copyIfAbsent(String resourcePath, File targetFile) {
    if (targetFile.exists()) {
      return;
    }
    try (InputStream in = getResource(resourcePath)) {
      if (in == null) {
        getLogger().warning("Bundled resource not found: " + resourcePath);
        return;
      }
      Files.copy(in, targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      getLogger()
          .warning(
              "Could not copy "
                  + resourcePath
                  + " to "
                  + targetFile.getPath()
                  + ": "
                  + e.getMessage());
    }
  }

  public boolean isGuardInstalled() {
    return guardInstalled;
  }

  public SchedulerAdapter getSchedulerAdapter() {
    return schedulerAdapter;
  }

  public SyAuthConfig getConfiguration() {
    return config;
  }

  public ConfigLoadResult getConfigLoadResult() {
    return configLoadResult;
  }

  public MessageCatalog getMessageCatalog() {
    return messageCatalog;
  }

  public MessageService getMessageService() {
    return messageService;
  }

  public AuthStateRegistry getAuthStateRegistry() {
    return authStateRegistry;
  }

  public CommandGate getCommandGate() {
    return commandGate;
  }

  public RestrictionListener getRestrictionListener() {
    return restrictionListener;
  }

  public Clock getClock() {
    return clock;
  }

  public AccountService getAccountService() {
    return accountService;
  }

  public PlayerAuthCoordinator getCoordinator() {
    return coordinator;
  }

  public FailedAttemptTracker getFailedAttemptTracker() {
    return failedAttemptTracker;
  }

  public HashService getHashService() {
    return hashService;
  }

  public StorageExecutor getStorageExecutor() {
    return storageExecutor;
  }

  public AccountRepository getAccountRepository() {
    return accountRepository;
  }

  public SessionService getSessionService() {
    return sessionService;
  }

  public NetworkSessionManager getSessionManager() {
    return sessionManager;
  }

  public DialogService getDialogService() {
    return dialogService;
  }

  /** Internal listener creating centralized sessions after every successful authentication. */
  private final class SessionAuthListener implements Listener {
    @EventHandler(priority = EventPriority.MONITOR)
    public void onAuthenticated(PlayerAuthenticatedEvent event) {
      if (sessionManager != null) {
        sessionManager.onAuthenticated(event.getPlayer(), event.getMethod());
      }
    }
  }

  public NameReservations getNameReservations() {
    return nameReservations;
  }

  public PreLoginCache getPreLoginCache() {
    return preLoginCache;
  }

  public PreLoginListener getPreLoginListener() {
    return preLoginListener;
  }

  public JoinQuitListener getJoinQuitListener() {
    return joinQuitListener;
  }

  public CommandLogFilter getCommandLogFilter() {
    return commandLogFilter;
  }

  public SyAuthApi getApi() {
    return api;
  }

  public AuditService getAuditService() {
    return auditService;
  }

  public AntiBotService getAntiBotService() {
    return antiBotService;
  }
}
