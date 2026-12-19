package com.syauth.platform.paper.bedrock;

import com.syauth.api.event.AuthMethod;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.AuthState;
import com.syauth.core.bedrock.BedrockAuthOutcome;
import com.syauth.core.net.IpPolicy;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.entity.Player;

/**
 * Orchestrates built-in Bedrock authentication for Floodgate-verified players.
 *
 * <p>Identity is resolved once on the main thread via the {@link FloodgateBridge}; all account and
 * hashing work runs on the storage/hash executors and returns to the main thread through the {@link
 * SchedulerAdapter}. Each join produces exactly one terminal action: authenticate, start the normal
 * prompt flow, or disconnect.
 */
public final class BedrockAuthService {

  private final FloodgateBridge bridge;
  private final Supplier<SyAuthConfig> configSupplier;
  private final AccountService accountService;
  private final PlayerAuthCoordinator coordinator;
  private final MessageService messageService;
  private final SchedulerAdapter schedulerAdapter;
  private final com.syauth.core.audit.AuditService auditService;
  private final Logger logger;
  private NetworkSessionManager sessionManager;

  /** Attaches the session manager for server-switch diagnostics (may be null). */
  public void setNetworkSessionManager(NetworkSessionManager sessionManager) {
    this.sessionManager = sessionManager;
  }

  public BedrockAuthService(
      FloodgateBridge bridge,
      Supplier<SyAuthConfig> configSupplier,
      AccountService accountService,
      PlayerAuthCoordinator coordinator,
      MessageService messageService,
      SchedulerAdapter schedulerAdapter,
      com.syauth.core.audit.AuditService auditService,
      Logger logger) {
    this.bridge = Objects.requireNonNull(bridge, "bridge cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.schedulerAdapter =
        Objects.requireNonNull(schedulerAdapter, "schedulerAdapter cannot be null");
    this.auditService = auditService;
    this.logger = Objects.requireNonNull(logger, "logger cannot be null");
  }

  /** Returns the configured bridge (for status reporting and tests). */
  public FloodgateBridge bridge() {
    return bridge;
  }

  /**
   * Whether the Bedrock subsystem can authenticate players at all (Floodgate present).
   *
   * @return true when the bridge is available
   */
  public boolean isAvailable() {
    return bridge.isAvailable();
  }

  /**
   * Whether the given UUID is a genuinely Floodgate-verified Bedrock identity that SyAuth is
   * configured to handle (Bedrock support enabled).
   *
   * @param uuid player UUID
   * @return true only when Floodgate confirms the identity
   */
  public boolean isVerifiedAtPreLogin(UUID uuid) {
    SyAuthConfig config = config();
    return config != null
        && config.bedrock().enabled()
        && bridge.isAvailable()
        && bridge.isFloodgateId(uuid);
  }

  /**
   * Whether the given UUID is a genuinely Floodgate-verified Bedrock identity.
   *
   * @param uuid player UUID
   * @return true only when Floodgate confirms the identity
   */
  public boolean isFloodgateId(UUID uuid) {
    return bridge.isAvailable() && bridge.isFloodgateId(uuid);
  }

  private SyAuthConfig config() {
    return configSupplier.get();
  }

  private boolean bypassPasswordLogin(SyAuthConfig config) {
    return config != null
        && config.bedrock().enabled()
        && config.bedrock().behavior().bypassPasswordLogin();
  }

  /**
   * Decides whether SyAuth should take over authentication for this join.
   *
   * @param player joined player
   * @param challengeRequired whether the anti-bot challenge was requested at pre-login
   * @return true when the bedrock auto-authentication path must handle the join
   */
  public boolean shouldHandleJoin(Player player, boolean challengeRequired) {
    if (player == null) {
      return false;
    }
    SyAuthConfig config = config();
    if (!bypassPasswordLogin(config)) {
      return false;
    }
    if (!config.bedrock().behavior().bypassLoginDialog()) {
      return false;
    }
    if (!bridge.isAvailable()) {
      return false;
    }
    if (!bridge.identity(player.getUniqueId(), player.getName()).isPresent()) {
      return false;
    }
    if (challengeRequired) {
      return false;
    }
    return true;
  }

  /**
   * Runs the Bedrock auto-registration/auto-login flow for a verified player. Must be called on the
   * main thread from the join handler after the pre-login session has been consumed.
   *
   * @param player joined player
   */
  public void handleJoin(Player player) {
    handleJoin(player, false);
  }

  /**
   * Runs the Bedrock auto-registration/auto-login flow for a verified player.
   *
   * @param player joined player
   * @param registered whether the pre-login check found an existing account, used only for the
   *     fallback prompt when identity resolution unexpectedly fails
   */
  public void handleJoin(Player player, boolean registered) {
    Objects.requireNonNull(player, "player cannot be null");
    SyAuthConfig config = config();
    Optional<BedrockIdentity> identityOpt = bridge.identity(player.getUniqueId(), player.getName());
    if (config == null || identityOpt.isEmpty()) {
      coordinator.startSession(
          player,
          registered ? AuthState.UNAUTHENTICATED_REGISTERED : AuthState.UNAUTHENTICATED_NEW);
      return;
    }
    BedrockIdentity identity = identityOpt.get();

    String ip = getPlayerIp(player);
    int maxPerIp = config.registration().maxAccountsPerIp();
    boolean bypassLimit = player.hasPermission("syauth.bypass.ip-limit");
    int limitToPass = 0;
    if (maxPerIp > 0 && coordinator.getPlayerIpKey(player).isPresent() && !bypassLimit) {
      limitToPass = maxPerIp;
    }

    accountService
        .bedrockAuthenticate(
            identity.name(),
            identity.playerId().toString(),
            ip,
            config.bedrock().autoRegister(),
            config.bedrock().autoLogin(),
            limitToPass,
            config.bedrock().security().passwordLength())
        .thenAccept(
            outcome -> schedulerAdapter.runSync(() -> completeJoin(player, identity, ip, outcome)));
  }

  private void completeJoin(
      Player player, BedrockIdentity identity, String ip, BedrockAuthOutcome outcome) {
    if (!player.isOnline()) {
      // The player disconnected while account work was in flight. Never authenticate an offline
      // player or dispatch events for a session that no longer exists.
      return;
    }
    SyAuthConfig config = config();
    String nameKey = NameNormalizer.toKey(player.getName());

    if (outcome instanceof BedrockAuthOutcome.ExistingAuthenticated) {
      coordinator.setAuthenticated(player, AuthMethod.BEDROCK_AUTO_LOGIN);
      recordAudit(AuditType.BEDROCK_AUTO_LOGIN, nameKey, ip, identity.playerId());
      messageService.send(player, "bedrock.auto-login");
      notifySwitch(player, true);
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.AutoRegistered) {
      coordinator.setAuthenticated(player, AuthMethod.BEDROCK_AUTO_REGISTER);
      recordAudit(AuditType.BEDROCK_AUTO_REGISTER, nameKey, ip, identity.playerId());
      messageService.send(player, "bedrock.auto-register");
      notifySwitch(player, true);
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.ExistingNotAutoLoggedIn) {
      coordinator.startSession(player, AuthState.UNAUTHENTICATED_REGISTERED);
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.NotRegistered) {
      coordinator.startSession(player, AuthState.UNAUTHENTICATED_NEW);
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.NameCollision collision) {
      boolean prevent = config != null && config.bedrock().identity().preventNameCollision();
      if (prevent) {
        recordAudit(AuditType.BEDROCK_NAME_COLLISION, nameKey, ip, identity.playerId());
        player.kick(messageService.render("bedrock.name-collision"));
        logger.warning(
            "Blocked Bedrock join for "
                + nameKey
                + " (uuid="
                + identity.playerId()
                + "): username is owned by account "
                + collision.existing().nameLower());
        return;
      }
      coordinator.startSession(player, AuthState.UNAUTHENTICATED_REGISTERED);
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.IpLimit limit) {
      recordAudit(AuditType.IP_LIMIT_REACHED, nameKey, ip, identity.playerId());
      player.kick(
          messageService.render(
              "register.ip-limit", Map.of("max", String.valueOf(limit.maxAccountsPerIp()))));
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.Busy) {
      player.kick(messageService.render("error.busy"));
      return;
    }

    if (outcome instanceof BedrockAuthOutcome.Failure failure) {
      logger.log(
          Level.WARNING,
          "Bedrock authentication failed for "
              + nameKey
              + " (uuid="
              + identity.playerId()
              + "): "
              + failure.reason());
      player.kick(messageService.render("error.unavailable"));
    }
  }

  private void notifySwitch(Player player, boolean authenticated) {
    NetworkSessionManager manager = sessionManager;
    if (manager != null) {
      manager.onServerArrival(player, authenticated);
    }
  }

  private void recordAudit(AuditType type, String nameKey, String ip, UUID playerId) {
    if (auditService != null) {
      coordinator.recordAudit(type, nameKey, ip, "bedrock-uuid=" + playerId);
    }
  }

  private String getPlayerIp(Player player) {
    InetSocketAddress addr = player.getAddress();
    if (addr != null && addr.getAddress() != null) {
      return IpPolicy.exact(addr.getAddress());
    }
    return "127.0.0.1";
  }
}
