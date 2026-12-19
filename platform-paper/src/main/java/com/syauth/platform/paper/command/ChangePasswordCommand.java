package com.syauth.platform.paper.command;

import com.syauth.core.account.AccountService;
import com.syauth.core.account.ChangeResult;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.account.PasswordIssue;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.auth.LoginThrottle;
import com.syauth.core.net.IpPolicy;
import com.syauth.core.util.DurationFormat;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/** Handles player /changepassword command execution. */
public final class ChangePasswordCommand implements CommandExecutor, TabCompleter {

  private final AccountService accountService;
  private final AuthStateRegistry authStateRegistry;
  private final PlayerAuthCoordinator coordinator;
  private final SchedulerAdapter schedulerAdapter;
  private final MessageService messageService;
  private final Supplier<SyAuthConfig> configSupplier;
  private final NetworkSessionManager sessionManager;

  public ChangePasswordCommand(
      AccountService accountService,
      AuthStateRegistry authStateRegistry,
      PlayerAuthCoordinator coordinator,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SyAuthConfig> configSupplier,
      NetworkSessionManager sessionManager) {
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.schedulerAdapter =
        Objects.requireNonNull(schedulerAdapter, "schedulerAdapter cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.sessionManager = sessionManager;
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (!(sender instanceof Player player)) {
      messageService.send(sender, "command.player-only");
      return true;
    }

    if (!authStateRegistry.isAuthenticated(player.getName())) {
      messageService.send(player, "auth.not-logged-in");
      return true;
    }

    if (!AuthCommandValidators.validateChangePasswordArgs(args)) {
      messageService.send(player, "command.changepassword.usage");
      return true;
    }

    String ip = getPlayerIp(player);
    String nameKey = NameNormalizer.toKey(player.getName());

    LoginThrottle.Decision decision = coordinator.checkThrottle(player);
    if (decision instanceof LoginThrottle.Decision.Locked locked) {
      coordinator.recordAudit(AuditType.LOCKOUT, nameKey, ip, locked.scope().name());
      String timeStr = DurationFormat.shortText(locked.remainingSeconds());
      messageService.send(player, "auth.locked", Map.of("time", timeStr));
      return true;
    }

    char[] oldPassword = args[0].toCharArray();
    char[] newPassword = args[1].toCharArray();

    accountService
        .changePassword(player.getName(), oldPassword, newPassword)
        .thenAccept(
            result ->
                schedulerAdapter.runSync(
                    () -> {
                      if (!player.isOnline()) {
                        return;
                      }
                      if (result instanceof ChangeResult.Success) {
                        coordinator.invalidateSession(player.getName());
                        coordinator.recordAudit(AuditType.PASSWORD_CHANGED, nameKey, ip, null);
                        if (sessionManager != null) {
                          sessionManager.onPasswordChanged(player.getName(), player);
                        }
                        messageService.send(player, "auth.change-success");
                      } else if (result instanceof ChangeResult.WrongPassword) {
                        coordinator.recordThrottleFailure(player);
                        messageService.send(player, "auth.wrong-password");
                      } else if (result instanceof ChangeResult.PasswordRejected rej) {
                        sendPasswordIssue(player, rej.issue());
                      } else if (result instanceof ChangeResult.NotRegistered) {
                        messageService.send(player, "auth.not-registered");
                      } else if (result instanceof ChangeResult.Busy) {
                        messageService.send(player, "error.busy");
                      } else {
                        messageService.send(player, "error.internal");
                      }
                    }));

    return true;
  }

  private String getPlayerIp(Player player) {
    InetSocketAddress addr = player.getAddress();
    if (addr != null && addr.getAddress() != null) {
      return IpPolicy.exact(addr.getAddress());
    }
    return "127.0.0.1";
  }

  private void sendPasswordIssue(Player player, PasswordIssue issue) {
    SyAuthConfig config = configSupplier.get();
    switch (issue) {
      case TOO_SHORT ->
          messageService.send(
              player,
              "password.too-short",
              Map.of("min", String.valueOf(config.auth().password().minLength())));
      case TOO_LONG ->
          messageService.send(
              player,
              "password.too-long",
              Map.of("max", String.valueOf(config.auth().password().maxLength())));
      case CONTAINS_WHITESPACE -> messageService.send(player, "password.whitespace");
      case SAME_AS_NAME -> messageService.send(player, "password.same-as-name");
      case CONTAINS_NAME -> messageService.send(player, "password.contains-name");
      case REPEATED_CHARACTER -> messageService.send(player, "password.repeated-char");
      case COMMON_PASSWORD -> messageService.send(player, "password.common");
    }
  }

  @Override
  public List<String> onTabComplete(
      CommandSender sender, Command command, String alias, String[] args) {
    return Collections.emptyList();
  }
}
