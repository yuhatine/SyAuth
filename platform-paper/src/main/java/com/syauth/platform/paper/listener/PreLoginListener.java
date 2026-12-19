package com.syauth.platform.paper.listener;

import com.syauth.core.account.AccountService;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.account.NameReservations;
import com.syauth.core.auth.LoginThrottle;
import com.syauth.core.auth.SessionRecord;
import com.syauth.core.net.IpPolicy;
import com.syauth.platform.paper.antibot.AntiBotService;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PreLoginCache;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageService;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerLoginEvent;

/**
 * Handles early connection stages: username pattern validation, name reservation conflict checks,
 * asynchronous account lookup, and fail-closed reservation cleanup.
 */
public final class PreLoginListener implements Listener {

  private final AccountService accountService;
  private final NameReservations nameReservations;
  private final PreLoginCache preLoginCache;
  private final MessageService messageService;
  private final Supplier<SyAuthConfig> configSupplier;
  private final LoginThrottle throttle;
  private final com.syauth.core.audit.AuditService auditService;
  private final Logger logger;
  private final Predicate<UUID> bedrockVerified;
  private final NetworkSessionManager sessionManager;

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Logger logger) {
    this(
        accountService,
        nameReservations,
        preLoginCache,
        messageService,
        configSupplier,
        null,
        null,
        null,
        logger,
        null,
        null);
  }

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      LoginThrottle throttle,
      Logger logger) {
    this(
        accountService,
        nameReservations,
        preLoginCache,
        messageService,
        configSupplier,
        throttle,
        null,
        null,
        logger,
        null,
        null);
  }

  private final AntiBotService antiBotService;

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      LoginThrottle throttle,
      com.syauth.core.audit.AuditService auditService,
      Logger logger) {
    this(
        accountService,
        nameReservations,
        preLoginCache,
        messageService,
        configSupplier,
        throttle,
        auditService,
        null,
        logger,
        null,
        null);
  }

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      LoginThrottle throttle,
      com.syauth.core.audit.AuditService auditService,
      AntiBotService antiBotService,
      Logger logger) {
    this(
        accountService,
        nameReservations,
        preLoginCache,
        messageService,
        configSupplier,
        throttle,
        auditService,
        antiBotService,
        logger,
        null,
        null);
  }

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      LoginThrottle throttle,
      com.syauth.core.audit.AuditService auditService,
      AntiBotService antiBotService,
      Logger logger,
      Predicate<UUID> bedrockVerified,
      NetworkSessionManager sessionManager) {
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.nameReservations =
        Objects.requireNonNull(nameReservations, "nameReservations cannot be null");
    this.preLoginCache = Objects.requireNonNull(preLoginCache, "preLoginCache cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.throttle = throttle;
    this.auditService = auditService;
    this.antiBotService = antiBotService;
    this.logger = Objects.requireNonNull(logger, "logger cannot be null");
    this.bedrockVerified = bedrockVerified;
    this.sessionManager = sessionManager;
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onAsyncPlayerPreLogin(AsyncPlayerPreLoginEvent event) {
    if (antiBotService != null) {
      antiBotService.recordConnection(event.getAddress());
    }

    String name = event.getName();
    SyAuthConfig config = configSupplier.get();
    boolean verifiedBedrock =
        bedrockVerified != null
            && config.bedrock().enabled()
            && bedrockVerified.test(event.getUniqueId());
    boolean bedrockDialogBypass =
        verifiedBedrock && config.bedrock().behavior().bypassLoginDialog();
    Pattern pattern = config.auth().compiledNamePattern();
    if ((name == null || !pattern.matcher(name).matches()) && !verifiedBedrock) {
      if (auditService != null) {
        String ip = event.getAddress() != null ? IpPolicy.exact(event.getAddress()) : null;
        auditService.record(
            new com.syauth.core.audit.AuditEvent(
                0,
                com.syauth.core.audit.AuditType.PREJOIN_DENIED,
                NameNormalizer.toKey(name != null ? name : ""),
                ip,
                "invalid-name"));
      }
      event.disallow(
          AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messageService.render("error.invalid-name"));
      return;
    }

    if (throttle != null && event.getAddress() != null) {
      IpPolicy ipPolicy =
          new IpPolicy(config.ip().treatLoopbackAsUnusable(), config.ip().exemptAddresses());
      Optional<String> ipKey = ipPolicy.key(event.getAddress());
      if (throttle.isIpLocked(ipKey)) {
        if (auditService != null) {
          String ip = IpPolicy.exact(event.getAddress());
          auditService.record(
              new com.syauth.core.audit.AuditEvent(
                  0,
                  com.syauth.core.audit.AuditType.PREJOIN_DENIED,
                  NameNormalizer.toKey(name),
                  ip,
                  "ip-locked"));
        }
        event.disallow(
            AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messageService.render("error.ip-locked"));
        return;
      }
    }

    String key = NameNormalizer.toKey(name);
    if (nameReservations.isReserved(key)) {
      if (auditService != null) {
        String ip = event.getAddress() != null ? IpPolicy.exact(event.getAddress()) : null;
        auditService.record(
            new com.syauth.core.audit.AuditEvent(
                0, com.syauth.core.audit.AuditType.PREJOIN_DENIED, key, ip, "duplicate"));
      }
      event.disallow(
          AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
          messageService.render("error.already-online"));
      return;
    }

    boolean registered;
    Optional<String> lastIp = Optional.empty();
    try {
      AccountService.RegistrationCheck check =
          accountService.checkRegistration(name).get(5, TimeUnit.SECONDS);
      registered = check.registered();
      lastIp = check.lastIp();
    } catch (Throwable t) {
      if (auditService != null) {
        String ip = event.getAddress() != null ? IpPolicy.exact(event.getAddress()) : null;
        auditService.record(
            new com.syauth.core.audit.AuditEvent(
                0, com.syauth.core.audit.AuditType.PREJOIN_DENIED, key, ip, "unavailable"));
      }
      logger.warning("Failed to check registration for " + name + ": " + t.getClass().getName());
      event.disallow(
          AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messageService.render("error.unavailable"));
      return;
    }

    Optional<SessionRecord> networkSession = Optional.empty();
    if (sessionManager != null) {
      SessionRecord record =
          sessionManager.validateForPreLogin(name, event.getUniqueId(), event.getAddress());
      networkSession = Optional.ofNullable(record);
    }

    boolean challengeRequired = false;
    if (antiBotService != null && !bedrockDialogBypass) {
      com.syauth.core.antibot.RiskAssessment assessment =
          antiBotService.evaluatePreLogin(name, event.getAddress(), registered, lastIp);
      SyAuthConfig currentConfig = configSupplier.get();
      com.syauth.core.antibot.AntiBotAction action =
          com.syauth.core.antibot.AntiBotAction.decide(
              currentConfig.antiBot().mode(), assessment.decision(), false);
      if (action == com.syauth.core.antibot.AntiBotAction.DENY) {
        if (auditService != null) {
          String ipStr = event.getAddress() != null ? IpPolicy.exact(event.getAddress()) : null;
          String signalsStr =
              assessment.signals().stream()
                  .map(com.syauth.core.antibot.Signal::code)
                  .collect(java.util.stream.Collectors.joining(","));
          String detail =
              String.format(
                  java.util.Locale.ROOT,
                  "decision=deny;score=%d;signals=%s",
                  assessment.score(),
                  signalsStr.isEmpty() ? "none" : signalsStr);
          auditService.record(
              new com.syauth.core.audit.AuditEvent(
                  0, com.syauth.core.audit.AuditType.ANTIBOT_DENIED, key, ipStr, detail));
        }
        event.disallow(
            AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messageService.render("antibot.denied"));
        return;
      } else if (action == com.syauth.core.antibot.AntiBotAction.START_CHALLENGE) {
        challengeRequired = true;
      }
    }

    preLoginCache.put(
        event.getUniqueId(), name, registered, lastIp, challengeRequired, networkSession);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void onPlayerLogin(PlayerLoginEvent event) {
    if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) {
      return;
    }

    Player player = event.getPlayer();
    boolean reserved = nameReservations.reserve(player.getName(), player.getUniqueId());
    if (!reserved) {
      event.disallow(
          PlayerLoginEvent.Result.KICK_OTHER, messageService.render("error.already-online"));
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onPlayerLoginMonitor(PlayerLoginEvent event) {
    if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) {
      Player player = event.getPlayer();
      nameReservations.release(player.getName(), player.getUniqueId());
    }
  }
}
