package com.syauth.platform.paper.command;

import com.syauth.api.event.AuthMethod;
import com.syauth.core.account.AccountInfo;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.AdminDeleteResult;
import com.syauth.core.account.AdminSetPasswordResult;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.account.PasswordIssue;
import com.syauth.core.antibot.AttackMode;
import com.syauth.core.antibot.RiskPresets;
import com.syauth.core.audit.AuditEvent;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.SessionRecord;
import com.syauth.core.net.IpPolicy;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.dialog.DialogService;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import com.syauth.platform.paper.storage.SqliteMysqlMigrator;
import java.net.InetAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/** Handles /syauth administrative command execution and tab completion. */
public final class AdminCommand implements CommandExecutor, TabCompleter {

  private static final DateTimeFormatter AUDIT_DATE_FORMATTER =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

  private final AccountService accountService;
  private final PlayerAuthCoordinator coordinator;
  private final SchedulerAdapter schedulerAdapter;
  private final MessageService messageService;
  private final Consumer<CommandSender> reloadHandler;
  private final Supplier<SyAuthConfig> configSupplier;
  private final com.syauth.platform.paper.antibot.AntiBotService antiBotService;
  private final NetworkSessionManager sessionManager;
  private final Path dataFolder;
  private final DialogService dialogService;

  public AdminCommand(
      AccountService accountService,
      PlayerAuthCoordinator coordinator,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Consumer<CommandSender> reloadHandler) {
    this(
        accountService,
        coordinator,
        schedulerAdapter,
        messageService,
        configSupplier,
        reloadHandler,
        null,
        null,
        null,
        null);
  }

  public AdminCommand(
      AccountService accountService,
      PlayerAuthCoordinator coordinator,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      Consumer<CommandSender> reloadHandler,
      com.syauth.platform.paper.antibot.AntiBotService antiBotService,
      NetworkSessionManager sessionManager,
      Path dataFolder,
      DialogService dialogService) {
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.schedulerAdapter =
        Objects.requireNonNull(schedulerAdapter, "schedulerAdapter cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.reloadHandler = Objects.requireNonNull(reloadHandler, "reloadHandler cannot be null");
    this.antiBotService = antiBotService;
    this.sessionManager = sessionManager;
    this.dataFolder = dataFolder;
    this.dialogService = dialogService;
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (args != null && args.length > 0 && "dialog".equalsIgnoreCase(args[0])) {
      if (!(sender instanceof Player player)) {
        messageService.send(sender, "command.player-only");
        return true;
      }
      if (!player.hasPermission("syauth.dialog")) {
        messageService.send(player, "admin.no-permission");
        return true;
      }
      if (dialogService != null && dialogService.openStatus(player)) {
        return true;
      }
      messageService.send(player, "admin.dialog-unavailable");
      return true;
    }
    if (!sender.hasPermission("syauth.admin")) {
      messageService.send(sender, "admin.no-permission");
      return true;
    }

    if (args == null || args.length == 0) {
      messageService.send(sender, "admin.usage");
      return true;
    }

    String sub = args[0].toLowerCase(Locale.ROOT);
    switch (sub) {
      case "reload" -> {
        coordinator.recordAudit(AuditType.ADMIN_ACTION, null, null, sender.getName() + " reload");
        reloadHandler.accept(sender);
        return true;
      }
      case "info" -> {
        if (args.length < 2) {
          sender.sendMessage("§cUsage: /syauth info <player>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION,
            NameNormalizer.toKey(args[1]),
            null,
            sender.getName() + " info");
        handleInfo(sender, args[1]);
        return true;
      }
      case "unregister" -> {
        if (args.length < 2) {
          sender.sendMessage("§cUsage: /syauth unregister <player>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION,
            NameNormalizer.toKey(args[1]),
            null,
            sender.getName() + " unregister");
        handleUnregister(sender, args[1]);
        return true;
      }
      case "changepassword" -> {
        if (args.length < 3) {
          sender.sendMessage("§cUsage: /syauth changepassword <player> <newPassword>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION,
            NameNormalizer.toKey(args[1]),
            null,
            sender.getName() + " changepassword");
        handleChangePassword(sender, args[1], args[2]);
        return true;
      }
      case "forcelogin" -> {
        if (args.length < 2) {
          sender.sendMessage("§cUsage: /syauth forcelogin <player>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION,
            NameNormalizer.toKey(args[1]),
            null,
            sender.getName() + " forcelogin");
        handleForceLogin(sender, args[1]);
        return true;
      }
      case "unlock" -> {
        if (args.length < 2) {
          sender.sendMessage("§cUsage: /syauth unlock <player>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION,
            NameNormalizer.toKey(args[1]),
            null,
            sender.getName() + " unlock");
        handleUnlock(sender, args[1]);
        return true;
      }
      case "unlock-ip" -> {
        if (args.length < 2) {
          sender.sendMessage("§cUsage: /syauth unlock-ip <ip>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION, null, null, sender.getName() + " unlock-ip");
        handleUnlockIp(sender, args[1]);
        return true;
      }
      case "migrate" -> {
        if (args.length < 2 || !"mysql".equalsIgnoreCase(args[1])) {
          sender.sendMessage("§cUsage: /syauth migrate mysql backup-confirmed");
          return true;
        }
        if (dataFolder == null) {
          sender.sendMessage("§cMigration is not available on this server.");
          return true;
        }
        boolean confirmed = args.length >= 3 && "backup-confirmed".equalsIgnoreCase(args[2]);
        if (!confirmed) {
          sender.sendMessage(
              "§cRefusing to migrate without confirmation. Back up accounts.db first, then run:"
                  + " /syauth migrate mysql backup-confirmed");
          return true;
        }
        SyAuthConfig current = configSupplier.get();
        Path sqliteFile = dataFolder.resolve(current.storage().sqliteFile());
        com.syauth.core.storage.DatabaseConfig target = current.storage().toMysqlDatabaseConfig();
        sender.sendMessage("§eMigration started (source is read-only, conflicts are skipped)...");
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION, null, null, sender.getName() + " migrate mysql");
        schedulerAdapter.runAsync(
            () -> {
              SqliteMysqlMigrator.Result result =
                  SqliteMysqlMigrator.migrate(
                      sqliteFile, target, java.util.logging.Logger.getLogger("SyAuth"));
              schedulerAdapter.runSync(
                  () -> {
                    if (result.success()) {
                      messageService.send(
                          sender,
                          "admin.migrate.result",
                          Map.of(
                              "copied", String.valueOf(result.accountsCopied()),
                              "skipped", String.valueOf(result.accountsSkipped()),
                              "audit", String.valueOf(result.auditRowsCopied())));
                    } else if (result.sourceMissing()) {
                      messageService.send(sender, "admin.migrate.no-source");
                    } else {
                      messageService.send(
                          sender, "admin.migrate.failed", Map.of("reason", result.failureReason()));
                    }
                  });
            });
        return true;
      }
      case "session" -> {
        if (sessionManager == null) {
          sender.sendMessage("§cSessions are not enabled on this server.");
          return true;
        }
        if (args.length < 2) {
          sender.sendMessage(
              "§cUsage: /syauth session <player> | /syauth session revoke <player> | /syauth session revokeall <player>");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION, null, null, sender.getName() + " session " + args[1]);
        handleSessionCommand(sender, args);
        return true;
      }
      case "audit" -> {
        if (args.length < 2) {
          sender.sendMessage("§cUsage: /syauth audit <player> [count]");
          return true;
        }
        coordinator.recordAudit(
            AuditType.ADMIN_ACTION,
            NameNormalizer.toKey(args[1]),
            null,
            sender.getName() + " audit");
        handleAudit(sender, args[1], args.length > 2 ? args[2] : null);
        return true;
      }
      case "antibot" -> {
        handleAntiBot(sender, args);
        return true;
      }
      default -> {
        messageService.send(sender, "admin.usage");
        return true;
      }
    }
  }

  private void handleInfo(CommandSender sender, String targetName) {
    accountService
        .info(targetName)
        .thenAccept(
            optInfo ->
                schedulerAdapter.runSync(
                    () -> {
                      if (optInfo.isEmpty()) {
                        messageService.send(
                            sender, "admin.player-not-found", Map.of("player", targetName));
                        return;
                      }
                      AccountInfo info = optInfo.get();
                      String regTime = Instant.ofEpochMilli(info.registeredAt()).toString();
                      String lastLogin =
                          info.lastLoginAt() != null
                              ? Instant.ofEpochMilli(info.lastLoginAt()).toString()
                              : "Never";
                      String lastIp = info.lastIp() != null ? info.lastIp() : "None";

                      messageService.send(
                          sender, "admin.info-header", Map.of("player", info.realName()));
                      messageService.send(
                          sender, "admin.info-real-name", Map.of("real_name", info.realName()));
                      messageService.send(
                          sender, "admin.info-registered-at", Map.of("registered_at", regTime));
                      messageService.send(
                          sender, "admin.info-last-login", Map.of("last_login", lastLogin));
                      messageService.send(
                          sender,
                          "admin.info-platform",
                          Map.of("platform", info.bedrock() ? "Bedrock" : "Java"));
                      messageService.send(sender, "admin.info-last-ip", Map.of("last_ip", lastIp));
                    }));
  }

  private void handleSessionCommand(CommandSender sender, String[] args) {
    String sub = args[1].toLowerCase(Locale.ROOT);
    if ("revoke".equals(sub) || "revokeall".equals(sub)) {
      if (args.length < 3) {
        sender.sendMessage("§cUsage: /syauth session " + sub + " <player>");
        return;
      }
      String targetName = args[2];
      boolean all = "revokeall".equals(sub);
      accountService
          .lookup(targetName)
          .thenAccept(
              opt ->
                  schedulerAdapter.runSync(
                      () -> {
                        if (opt.isEmpty()) {
                          messageService.send(
                              sender, "admin.player-not-found", Map.of("player", targetName));
                          return;
                        }
                        long accountId = opt.get().id();
                        var online = Bukkit.getPlayerExact(targetName);
                        var future =
                            all
                                ? sessionManager.revokeByAccount(online, accountId, "admin")
                                : sessionManager.revokeByAccount(online, accountId, "admin");
                        future.thenAccept(
                            count ->
                                schedulerAdapter.runSync(
                                    () -> {
                                      if (online != null && online.isOnline()) {
                                        sessionManager.dropAuthentication(
                                            online, "session-revoked", null, false);
                                      }
                                      coordinator.recordAudit(
                                          AuditType.SESSION_REVOKED,
                                          NameNormalizer.toKey(targetName),
                                          null,
                                          sender.getName() + " " + sub);
                                      messageService.send(
                                          sender,
                                          "admin.session-revoked",
                                          Map.of(
                                              "player",
                                              targetName,
                                              "count",
                                              String.valueOf(count)));
                                    }));
                      }));
      return;
    }
    // /syauth session <player> — show session status
    String targetName = args[1];
    accountService
        .lookup(targetName)
        .thenAccept(
            opt ->
                schedulerAdapter.runSync(
                    () -> {
                      if (opt.isEmpty()) {
                        messageService.send(
                            sender, "admin.player-not-found", Map.of("player", targetName));
                        return;
                      }
                      sessionManager
                          .findLatestByAccount(opt.get().id())
                          .thenAccept(
                              latest ->
                                  schedulerAdapter.runSync(
                                      () ->
                                          sendSessionStatus(
                                              sender, targetName, latest.orElse(null))));
                    }));
  }

  private void sendSessionStatus(CommandSender sender, String targetName, SessionRecord record) {
    messageService.send(sender, "admin.session-header", Map.of("player", targetName));
    if (record == null) {
      messageService.send(sender, "admin.session-none");
      return;
    }
    long now = System.currentTimeMillis();
    String state;
    if (record.revoked()) {
      state = "revoked";
    } else if (record.expiresAt() <= now) {
      state = "expired";
    } else {
      state = "active";
    }
    messageService.send(sender, "admin.session-state", Map.of("state", state));
    messageService.send(
        sender,
        "admin.session-expires",
        Map.of(
            "expires",
            AUDIT_DATE_FORMATTER.format(Instant.ofEpochMilli(record.expiresAt())),
            "created",
            AUDIT_DATE_FORMATTER.format(Instant.ofEpochMilli(record.createdAt()))));
    messageService.send(
        sender,
        "admin.session-last-activity",
        Map.of(
            "activity", AUDIT_DATE_FORMATTER.format(Instant.ofEpochMilli(record.lastActivity()))));
  }

  private void handleUnregister(CommandSender sender, String targetName) {
    accountService
        .adminDelete(targetName)
        .thenAccept(
            result ->
                schedulerAdapter.runSync(
                    () -> {
                      if (result instanceof AdminDeleteResult.Success) {
                        coordinator.invalidateSession(targetName);
                        Player target = Bukkit.getPlayerExact(targetName);
                        if (target != null && target.isOnline()) {
                          coordinator.setUnauthenticatedNew(target);
                          messageService.send(target, "restriction.must-register");
                        }
                        messageService.send(
                            sender, "admin.unregister-success", Map.of("player", targetName));
                      } else if (result instanceof AdminDeleteResult.NotRegistered) {
                        messageService.send(
                            sender, "admin.player-not-found", Map.of("player", targetName));
                      } else if (result instanceof AdminDeleteResult.Busy) {
                        messageService.send(sender, "error.busy");
                      } else {
                        messageService.send(sender, "error.internal");
                      }
                    }));
  }

  private void handleChangePassword(
      CommandSender sender, String targetName, String newPasswordStr) {
    char[] newPassword = newPasswordStr.toCharArray();
    accountService
        .adminSetPassword(targetName, newPassword)
        .thenAccept(
            result ->
                schedulerAdapter.runSync(
                    () -> {
                      if (result instanceof AdminSetPasswordResult.Success) {
                        coordinator.invalidateSession(targetName);
                        if (sessionManager != null) {
                          sessionManager.onPasswordChanged(targetName, null);
                        }
                        messageService.send(
                            sender, "admin.changepassword-success", Map.of("player", targetName));
                      } else if (result instanceof AdminSetPasswordResult.NotRegistered) {
                        messageService.send(
                            sender, "admin.player-not-found", Map.of("player", targetName));
                      } else if (result instanceof AdminSetPasswordResult.PasswordRejected rej) {
                        sendPasswordIssue(sender, rej.issue());
                      } else if (result instanceof AdminSetPasswordResult.Busy) {
                        messageService.send(sender, "error.busy");
                      } else {
                        messageService.send(sender, "error.internal");
                      }
                    }));
  }

  private void handleForceLogin(CommandSender sender, String targetName) {
    Player target = Bukkit.getPlayerExact(targetName);
    if (target == null || !target.isOnline()) {
      messageService.send(sender, "admin.player-not-online", Map.of("player", targetName));
      return;
    }

    coordinator.invalidateSession(target.getName());
    String targetIp = null;
    if (target.getAddress() != null && target.getAddress().getAddress() != null) {
      targetIp = IpPolicy.exact(target.getAddress().getAddress());
    }
    coordinator.recordAudit(
        AuditType.FORCE_LOGIN, NameNormalizer.toKey(target.getName()), targetIp, null);
    coordinator.setAuthenticated(target, AuthMethod.FORCED);
    messageService.send(sender, "admin.forcelogin-success", Map.of("player", target.getName()));
    messageService.send(target, "auth.login-success");
  }

  private void handleAudit(CommandSender sender, String targetName, String countArg) {
    int limit = 10;
    if (countArg != null) {
      try {
        limit = Math.max(1, Math.min(20, Integer.parseInt(countArg)));
      } catch (NumberFormatException ignored) {
        limit = 10;
      }
    }

    if (coordinator.auditService() == null) {
      messageService.send(sender, "admin.audit-empty", Map.of("player", targetName));
      return;
    }

    String nameLower = NameNormalizer.toKey(targetName);
    coordinator
        .auditService()
        .queryLogs(nameLower, limit)
        .thenAccept(
            logs ->
                schedulerAdapter.runSync(
                    () -> {
                      if (logs.isEmpty()) {
                        messageService.send(
                            sender, "admin.audit-empty", Map.of("player", targetName));
                        return;
                      }
                      messageService.send(
                          sender, "admin.audit-header", Map.of("player", targetName));
                      for (AuditEvent log : logs) {
                        String timeStr =
                            AUDIT_DATE_FORMATTER.format(Instant.ofEpochMilli(log.at()));
                        String ipStr =
                            (log.ip() != null && !log.ip().isBlank()) ? (" " + log.ip()) : "";
                        String detailStr =
                            (log.detail() != null && !log.detail().isBlank())
                                ? (" " + log.detail())
                                : "";
                        messageService.send(
                            sender,
                            "admin.audit-entry",
                            Map.of(
                                "time", timeStr,
                                "event", log.type().name(),
                                "ip", ipStr,
                                "detail", detailStr));
                      }
                    }));
  }

  private void handleUnlock(CommandSender sender, String targetName) {
    coordinator.throttle().unlockName(targetName);
    messageService.send(sender, "admin.unlock-success", Map.of("player", targetName));
  }

  private void handleUnlockIp(CommandSender sender, String rawIp) {
    try {
      InetAddress addr = InetAddress.getByName(rawIp);
      SyAuthConfig config = configSupplier.get();
      IpPolicy policy =
          new IpPolicy(
              config != null && config.ip().treatLoopbackAsUnusable(),
              config != null ? config.ip().exemptAddresses() : Collections.emptyList());
      Optional<String> ipKey = policy.key(addr);
      if (ipKey.isEmpty()) {
        messageService.send(sender, "admin.invalid-ip", Map.of("ip", rawIp));
        return;
      }
      coordinator.throttle().unlockIp(ipKey.get());
      messageService.send(sender, "admin.unlock-ip-success", Map.of("ip", rawIp));
    } catch (Exception e) {
      messageService.send(sender, "admin.invalid-ip", Map.of("ip", rawIp));
    }
  }

  private void sendPasswordIssue(CommandSender sender, PasswordIssue issue) {
    SyAuthConfig config = configSupplier.get();
    switch (issue) {
      case TOO_SHORT ->
          messageService.send(
              sender,
              "password.too-short",
              Map.of("min", String.valueOf(config.auth().password().minLength())));
      case TOO_LONG ->
          messageService.send(
              sender,
              "password.too-long",
              Map.of("max", String.valueOf(config.auth().password().maxLength())));
      case CONTAINS_WHITESPACE -> messageService.send(sender, "password.whitespace");
      case SAME_AS_NAME -> messageService.send(sender, "password.same-as-name");
      case CONTAINS_NAME -> messageService.send(sender, "password.contains-name");
      case REPEATED_CHARACTER -> messageService.send(sender, "password.repeated-char");
      case COMMON_PASSWORD -> messageService.send(sender, "password.common");
    }
  }

  private void handleAntiBot(CommandSender sender, String[] args) {
    if (antiBotService == null) {
      sender.sendMessage("§cAnti-bot service is not available.");
      return;
    }

    if (args.length < 2) {
      messageService.send(sender, "admin.antibot.usage");
      return;
    }

    String action = args[1].toLowerCase(Locale.ROOT);
    switch (action) {
      case "status" -> {
        SyAuthConfig config = configSupplier.get();
        RiskPresets.EffectiveThresholds thresholds =
            RiskPresets.resolve(
                config.antiBot().preset(),
                config.antiBot().challengeThreshold(),
                config.antiBot().denyThreshold(),
                config.antiBot().attackMode().triggerJoinsPer10s());
        AttackMode attackMode = antiBotService.attackMode();
        boolean attackActive = attackMode.isActive();
        String attackState;
        if (attackMode.isLockdown()) {
          attackState = "§cLOCKDOWN";
        } else if (attackActive) {
          attackState = "§cACTIVE";
        } else {
          attackState = "§aINACTIVE";
        }
        String attackSince = attackMode.since().map(Instant::toString).orElse("N/A");

        int joins10s = antiBotService.joinRateTracker().globalAttempts(Duration.ofSeconds(10));
        int joins60s = antiBotService.joinRateTracker().globalAttempts(Duration.ofSeconds(60));

        sender.sendMessage("§6=== SyAuth Anti-Bot Status ===");
        sender.sendMessage(
            "§7Mode: §e" + config.antiBot().mode() + " §7| Preset: §e" + config.antiBot().preset());
        sender.sendMessage(
            "§7Thresholds: §7Challenge: §e"
                + thresholds.challengeThreshold()
                + " §7| Deny: §e"
                + thresholds.denyThreshold()
                + " §7| Trigger/10s: §e"
                + thresholds.attackModeTrigger());

        sender.sendMessage("§7Attack Mode: " + attackState + " §7| Since: §e" + attackSince);
        sender.sendMessage(
            "§7Joins: §e" + joins10s + " §7in last 10s | §e" + joins60s + " §7in last 60s");
        sender.sendMessage(
            "§7Decisions: §aAllowed: "
                + antiBotService.allowedCount()
                + " §7| §eChallenged: "
                + antiBotService.challengedCount()
                + " §7| §cDenied: "
                + antiBotService.deniedCount());
        sender.sendMessage(
            "§7Challenges: §aPassed: "
                + antiBotService.challengesPassedCount()
                + " §7| §cFailed: "
                + antiBotService.challengesFailedCount());
        sender.sendMessage(
            "§7Lists: §7Allowlist: §e"
                + antiBotService.allowlistLoader().get().size()
                + " §7(loaded: "
                + antiBotService.allowlistLoader().lastLoaded()
                + ")");
        sender.sendMessage(
            "§7Lists: §7Greylist: §e"
                + antiBotService.greylistLoader().get().size()
                + " §7(loaded: "
                + antiBotService.greylistLoader().lastLoaded()
                + ")");
        sender.sendMessage(
            "§7Lists: §7Blocklist: §e"
                + antiBotService.blocklistLoader().get().size()
                + " §7(loaded: "
                + antiBotService.blocklistLoader().lastLoaded()
                + ")");
      }
      case "lockdown" -> {
        if (args.length < 3) {
          messageService.send(sender, "admin.antibot.lockdown.usage");
          return;
        }
        String stateArg = args[2].toLowerCase(Locale.ROOT);
        if ("on".equals(stateArg)) {
          antiBotService.attackMode().setLockdown(true);
          sender.sendMessage("§aAnti-bot manual lockdown has been engaged.");
        } else if ("off".equals(stateArg)) {
          antiBotService.attackMode().setLockdown(false);
          sender.sendMessage("§aAnti-bot manual lockdown has been disengaged.");
        } else {
          messageService.send(sender, "admin.antibot.lockdown.usage");
        }
      }
      case "score" -> {
        if (args.length < 3) {
          sender.sendMessage("§cUsage: /syauth antibot score <player>");
          return;
        }
        String target = args[2];
        String targetKey = NameNormalizer.toKey(target);
        Optional<com.syauth.core.antibot.RiskAssessment> assessmentOpt =
            antiBotService.assessmentStore().get(targetKey);
        if (assessmentOpt.isEmpty()) {
          sender.sendMessage("§cNo stored anti-bot assessment for " + target);
          return;
        }
        com.syauth.core.antibot.RiskAssessment assessment = assessmentOpt.get();
        String signalsStr =
            assessment.signals().isEmpty()
                ? "none"
                : assessment.signals().stream()
                    .map(s -> s.code() + " (" + (s.points() >= 0 ? "+" : "") + s.points() + ")")
                    .collect(java.util.stream.Collectors.joining(", "));

        sender.sendMessage("§6Anti-bot assessment for §e" + target + "§7:");
        sender.sendMessage(
            "§7Score: §e" + assessment.score() + " §7| Decision: §e" + assessment.decision());
        sender.sendMessage("§7Signals: §f" + signalsStr);
      }
      default -> messageService.send(sender, "admin.antibot.usage");
    }
  }

  @Override
  public List<String> onTabComplete(
      CommandSender sender, Command command, String alias, String[] args) {
    boolean hasPermission = sender != null && sender.hasPermission("syauth.admin");
    if (!hasPermission) {
      return Collections.emptyList();
    }

    List<String> onlineNames = new ArrayList<>();
    List<String> unauthenticatedNames = new ArrayList<>();
    for (Player p : Bukkit.getOnlinePlayers()) {
      String name = p.getName();
      onlineNames.add(name);
      if (!coordinator.authStateRegistry().isAuthenticated(name)) {
        unauthenticatedNames.add(name);
      }
    }

    return AdminTabCompleter.complete(true, args, onlineNames, unauthenticatedNames);
  }
}
