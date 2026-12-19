package com.syauth.velocity;

import com.google.inject.Inject;
import com.syauth.core.auth.SessionRecord;
import com.syauth.core.auth.SessionService;
import com.syauth.core.storage.StorageExecutor;
import com.syauth.core.storage.StorageHandle;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;

/**
 * Velocity-side SyAuth entry point: loads configuration, opens the shared database, registers
 * gate/switch/message listeners, and runs periodic session revalidation.
 */
@Plugin(
    id = "syauth",
    name = "SyAuth",
    version = "0.2.0",
    description =
        "SyAuth centralized authentication: database-backed cross-server sessions and Velocity authentication gate.",
    authors = {"SyAuth", "omnifyproject"})
public final class SyAuthVelocityPlugin {

  /** Plugin metadata id; must match {@code velocity-plugin.json}. */
  public static final String PLUGIN_ID = "syauth";

  private final ProxyServer proxy;
  private final org.slf4j.Logger slf4j;
  private final java.util.logging.Logger jul;
  private final Path dataDirectory;

  private VelocityConfig config;
  private StorageHandle storage;
  private SessionService sessionService;
  private StorageExecutor sessionExecutor;
  private AuthStateCache cache;
  private com.velocitypowered.api.scheduler.ScheduledTask revalidationTask;
  private Path configFile;

  @Inject
  public SyAuthVelocityPlugin(
      ProxyServer proxy, org.slf4j.Logger logger, @DataDirectory Path dataDirectory) {
    this.proxy = proxy;
    this.slf4j = logger != null ? logger : LoggerFactory.getLogger(PLUGIN_ID);
    this.jul = java.util.logging.Logger.getLogger("SyAuth");
    this.dataDirectory = dataDirectory != null ? dataDirectory : Path.of("plugins", PLUGIN_ID);
  }

  /** Lifecycle hook: called by the proxy when the plugin is enabled. */
  @com.velocitypowered.api.event.Subscribe
  public void onProxyInitialization(ProxyInitializeEvent event) {
    init();
  }

  private synchronized void init() {
    if (sessionService != null) {
      return;
    }
    try {
      this.configFile = dataDirectory.resolve("config.yml");
      this.config = VelocityConfigLoader.load(configFile, dataDirectory);
      this.cache = new AuthStateCache();

      if (!config.enabled()) {
        slf4j.info("SyAuth Velocity gate disabled (enabled: false)");
        return;
      }

      this.storage = com.syauth.core.storage.DatabaseFactory.open(config.database(), jul);
      this.sessionExecutor = new StorageExecutor(storage.sessionRepository());
      this.sessionService =
          new SessionService(storage.sessionRepository(), sessionExecutor, Clock.systemUTC(), jul);
      proxy.getChannelRegistrar().register(NetworkMessagesBridge.CHANNEL);
      proxy
          .getEventManager()
          .register(
              this,
              new VelocityConnectionListener(
                  proxy,
                  config,
                  cache,
                  this::lookupSession,
                  new NetworkMessagesBridge(proxy, config.sharedSecret(), slf4j),
                  slf4j));

      if (config.hasAuthenticationServer()) {
        if (config.revalidationSeconds() > 0) {
          this.revalidationTask =
              proxy
                  .getScheduler()
                  .buildTask(this, this::revalidateAll)
                  .delay(config.revalidationSeconds(), TimeUnit.SECONDS)
                  .repeat(config.revalidationSeconds(), TimeUnit.SECONDS)
                  .schedule();
        }
        slf4j.info(
            "SyAuth Velocity gate enabled: auth server='{}', shared database={}, messaging={}",
            config.authenticationServer(),
            config.usesMysql() ? "mysql" : "sqlite",
            config.messagingEnabled() ? "enabled" : "disabled (database polling)");
      } else {
        slf4j.error(
            "SyAuth Velocity gate cannot enforce routing: authentication-server is not"
                + " configured. All server switches are allowed until it is set.");
      }
    } catch (Throwable t) {
      // Fail closed: without a usable configuration/database the gate never silently allows
      // unauthenticated traffic; players simply stay on the configured default server.
      slf4j.error("SyAuth Velocity failed to initialize; the authentication gate is inactive", t);
      cleanup();
    }
  }

  /** Lifecycle hook: called by the proxy when the plugin is disabled. */
  @com.velocitypowered.api.event.Subscribe
  public void onProxyShutdown(ProxyShutdownEvent event) {
    cleanup();
  }

  private synchronized void cleanup() {
    if (revalidationTask != null) {
      try {
        revalidationTask.cancel();
      } catch (Throwable ignored) {
        // best-effort cancellation
      }
      revalidationTask = null;
    }
    if (sessionExecutor != null) {
      sessionExecutor.close();
      sessionExecutor = null;
    }
    if (storage != null) {
      storage.close();
      storage = null;
    }
  }

  /** Returns the loaded configuration (null when inactive). */
  public VelocityConfig config() {
    return config;
  }

  /** Returns the proxy authentication cache (null when inactive). */
  public AuthStateCache cache() {
    return cache;
  }

  /** Returns the shared session service (null when inactive). */
  public SessionService sessionService() {
    return sessionService;
  }

  /**
   * Looks up the active session for a player identity, completing exceptionally on storage failures
   * so callers can distinguish "no session" from "database problem".
   *
   * @param uuid player identity
   * @return future with the active session, or empty; may complete exceptionally
   */
  public CompletableFuture<Optional<SessionRecord>> lookupSession(UUID uuid) {
    if (sessionExecutor == null || sessionService == null) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    return sessionExecutor.submit(
        () -> sessionService.repository().findValid(uuid, System.currentTimeMillis()));
  }

  private void revalidateAll() {
    if (cache == null || sessionExecutor == null || sessionService == null) {
      return;
    }
    for (UUID uuid :
        proxy.getAllPlayers().stream()
            .map(com.velocitypowered.api.proxy.Player::getUniqueId)
            .toList()) {
      lookupSession(uuid)
          .thenAccept(
              found ->
                  cache.put(
                      uuid,
                      found.isPresent()
                          ? AuthStateCache.State.AUTHENTICATED
                          : AuthStateCache.State.UNAUTHENTICATED,
                      found.map(SessionRecord::expiresAt).orElse(0L),
                      System.currentTimeMillis()))
          .exceptionally(
              ex -> {
                cache.put(
                    uuid, AuthStateCache.State.VALIDATION_FAILED, 0L, System.currentTimeMillis());
                return null;
              });
    }
  }

  /** Returns whether signed network messages are configured. */
  public boolean messagingEnabled() {
    return config != null && config.messagingEnabled();
  }
}
