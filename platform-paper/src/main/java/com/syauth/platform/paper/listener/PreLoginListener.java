package com.swiftlogin.platform.paper.listener;

import com.swiftlogin.core.account.AccountService;
import com.swiftlogin.core.account.NameNormalizer;
import com.swiftlogin.core.account.NameReservations;
import com.swiftlogin.core.auth.LoginThrottle;
import com.swiftlogin.core.net.IpPolicy;
import com.swiftlogin.platform.paper.antibot.AntiBotService;
import com.swiftlogin.platform.paper.auth.PreLoginCache;
import com.swiftlogin.platform.paper.config.SwiftLoginConfig;
import com.swiftlogin.platform.paper.message.MessageService;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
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
  private final Supplier<SwiftLoginConfig> configSupplier;
  private final LoginThrottle throttle;
  private final com.swiftlogin.core.audit.AuditService auditService;
  private final Logger logger;

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier,
      Logger logger) {
    this(
        accountService,
        nameReservations,
        preLoginCache,
        messageService,
        configSupplier,
        null,
        null,
        logger);
  }

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier,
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
        logger);
  }

  private final AntiBotService antiBotService;

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier,
      LoginThrottle throttle,
      com.swiftlogin.core.audit.AuditService auditService,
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
        logger);
  }

  public PreLoginListener(
      AccountService accountService,
      NameReservations nameReservations,
      PreLoginCache preLoginCache,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier,
      LoginThrottle throttle,
      com.swiftlogin.core.audit.AuditService auditService,
      AntiBotService antiBotService,
      Logger logger) {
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
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onAsyncPlayerPreLogin(AsyncPlayerPreLoginEvent event) {
    if (antiBotService != null) {
      antiBotService.recordConnection(event.getAddress());
    }

    String name = event.getName();
    SwiftLoginConfig config = configSupplier.get();
    Pattern pattern = config.auth().compiledNamePattern();
    if (name == null || !pattern.matcher(name).matches()) {
      if (auditService != null) {
        String ip = event.getAddress() != null ? IpPolicy.exact(event.getAddress()) : null;
        auditService.record(
            new com.swiftlogin.core.audit.AuditEvent(
                0,
                com.swiftlogin.core.audit.AuditType.PREJOIN_DENIED,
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
              new com.swiftlogin.core.audit.AuditEvent(
                  0,
                  com.swiftlogin.core.audit.AuditType.PREJOIN_DENIED,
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
            new com.swiftlogin.core.audit.AuditEvent(
                0, com.swiftlogin.core.audit.AuditType.PREJOIN_DENIED, key, ip, "duplicate"));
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
            new com.swiftlogin.core.audit.AuditEvent(
                0, com.swiftlogin.core.audit.AuditType.PREJOIN_DENIED, key, ip, "unavailable"));
      }
      logger.warning("Failed to check registration for " + name + ": " + t.getClass().getName());
      event.disallow(
          AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messageService.render("error.unavailable"));
      return;
    }

    boolean challengeRequired = false;
    if (antiBotService != null) {
      com.swiftlogin.core.antibot.RiskAssessment assessment =
          antiBotService.evaluatePreLogin(name, event.getAddress(), registered, lastIp);
      SwiftLoginConfig currentConfig = configSupplier.get();
      com.swiftlogin.core.antibot.AntiBotAction action =
          com.swiftlogin.core.antibot.AntiBotAction.decide(
              currentConfig.antiBot().mode(), assessment.decision(), false);
      if (action == com.swiftlogin.core.antibot.AntiBotAction.DENY) {
        if (auditService != null) {
          String ipStr = event.getAddress() != null ? IpPolicy.exact(event.getAddress()) : null;
          String signalsStr =
              assessment.signals().stream()
                  .map(com.swiftlogin.core.antibot.Signal::code)
                  .collect(java.util.stream.Collectors.joining(","));
          String detail =
              String.format(
                  java.util.Locale.ROOT,
                  "decision=deny;score=%d;signals=%s",
                  assessment.score(),
                  signalsStr.isEmpty() ? "none" : signalsStr);
          auditService.record(
              new com.swiftlogin.core.audit.AuditEvent(
                  0, com.swiftlogin.core.audit.AuditType.ANTIBOT_DENIED, key, ipStr, detail));
        }
        event.disallow(
            AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messageService.render("antibot.denied"));
        return;
      } else if (action == com.swiftlogin.core.antibot.AntiBotAction.START_CHALLENGE) {
        challengeRequired = true;
      }
    }

    preLoginCache.put(event.getUniqueId(), name, registered, lastIp, challengeRequired);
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
