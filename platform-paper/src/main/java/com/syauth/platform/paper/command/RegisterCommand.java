package com.swiftlogin.platform.paper.command;

import com.swiftlogin.api.event.AuthMethod;
import com.swiftlogin.core.account.AccountService;
import com.swiftlogin.core.account.NameNormalizer;
import com.swiftlogin.core.account.PasswordIssue;
import com.swiftlogin.core.account.RegisterResult;
import com.swiftlogin.core.audit.AuditType;
import com.swiftlogin.core.auth.AuthState;
import com.swiftlogin.core.auth.AuthStateRegistry;
import com.swiftlogin.core.net.IpPolicy;
import com.swiftlogin.platform.paper.auth.PlayerAuthCoordinator;
import com.swiftlogin.platform.paper.config.SwiftLoginConfig;
import com.swiftlogin.platform.paper.message.MessageService;
import com.swiftlogin.platform.paper.scheduler.SchedulerAdapter;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/** Handles player /register command execution. */
public final class RegisterCommand implements CommandExecutor, TabCompleter {

  private final AccountService accountService;
  private final AuthStateRegistry authStateRegistry;
  private final PlayerAuthCoordinator coordinator;
  private final SchedulerAdapter schedulerAdapter;
  private final MessageService messageService;
  private final Supplier<SwiftLoginConfig> configSupplier;
  private final com.swiftlogin.platform.paper.antibot.AntiBotService antiBotService;

  public RegisterCommand(
      AccountService accountService,
      AuthStateRegistry authStateRegistry,
      PlayerAuthCoordinator coordinator,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier) {
    this(
        accountService,
        authStateRegistry,
        coordinator,
        schedulerAdapter,
        messageService,
        configSupplier,
        null);
  }

  public RegisterCommand(
      AccountService accountService,
      AuthStateRegistry authStateRegistry,
      PlayerAuthCoordinator coordinator,
      SchedulerAdapter schedulerAdapter,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier,
      com.swiftlogin.platform.paper.antibot.AntiBotService antiBotService) {
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.schedulerAdapter =
        Objects.requireNonNull(schedulerAdapter, "schedulerAdapter cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.antiBotService = antiBotService;
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (!(sender instanceof Player player)) {
      messageService.send(sender, "command.player-only");
      return true;
    }

    String nameKey = NameNormalizer.toKey(player.getName());
    if (antiBotService != null && antiBotService.challengeService().isPending(nameKey)) {
      messageService.send(player, "challenge.required");
      return true;
    }

    AuthState state =
        authStateRegistry.get(player.getName()).orElse(AuthState.UNAUTHENTICATED_REGISTERED);
    if (state == AuthState.AUTHENTICATED) {
      messageService.send(player, "auth.already-logged-in");
      return true;
    }
    if (state == AuthState.UNAUTHENTICATED_REGISTERED) {
      messageService.send(player, "auth.already-registered-hint");
      return true;
    }

    boolean requireConfirmation = configSupplier.get().auth().requirePasswordConfirmation();
    AuthCommandValidators.RegisterArgResult validation =
        AuthCommandValidators.validateRegisterArgs(args, requireConfirmation);

    if (validation == AuthCommandValidators.RegisterArgResult.MISSING_PASSWORD) {
      messageService.send(player, "command.register.usage");
      return true;
    }
    if (validation == AuthCommandValidators.RegisterArgResult.MISSING_CONFIRMATION) {
      messageService.send(player, "command.register.confirm-required");
      return true;
    }
    if (validation == AuthCommandValidators.RegisterArgResult.PASSWORDS_DONT_MATCH) {
      messageService.send(player, "command.register.passwords-dont-match");
      return true;
    }

    SwiftLoginConfig config = configSupplier.get();
    int configuredLimit = config != null ? config.registration().maxAccountsPerIp() : 0;
    Optional<String> ipKey = coordinator.getPlayerIpKey(player);
    boolean bypass = player.hasPermission("swiftlogin.bypass.ip-limit");

    int limitToPass = 0;
    if (configuredLimit > 0 && ipKey.isPresent() && !bypass) {
      limitToPass = configuredLimit;
    }

    char[] password = args[0].toCharArray();
    String ip = getPlayerIp(player);

    accountService
        .register(player.getName(), ip, password, limitToPass)
        .thenAccept(
            result ->
                schedulerAdapter.runSync(
                    () -> {
                      if (!player.isOnline()) {
                        return;
                      }
                      if (result instanceof RegisterResult.Success) {
                        coordinator.setAuthenticated(player, AuthMethod.REGISTER);
                        coordinator.recordAudit(
                            AuditType.REGISTER, NameNormalizer.toKey(player.getName()), ip, null);
                        messageService.send(player, "auth.register-success");
                      } else if (result instanceof RegisterResult.InvalidName) {
                        messageService.send(player, "error.invalid-name");
                      } else if (result instanceof RegisterResult.PasswordRejected rej) {
                        sendPasswordIssue(player, rej.issue());
                      } else if (result instanceof RegisterResult.AlreadyRegistered) {
                        messageService.send(player, "auth.already-registered");
                      } else if (result instanceof RegisterResult.IpLimitReached limitReached) {
                        coordinator.recordAudit(
                            AuditType.IP_LIMIT_REACHED,
                            NameNormalizer.toKey(player.getName()),
                            ip,
                            null);
                        messageService.send(
                            player,
                            "register.ip-limit",
                            Map.of("max", String.valueOf(limitReached.max())));
                      } else if (result instanceof RegisterResult.Busy) {
                        messageService.send(player, "error.busy");
                      } else {
                        messageService.send(player, "error.internal");
                      }
                    }));

    return true;
  }

  private void sendPasswordIssue(Player player, PasswordIssue issue) {
    SwiftLoginConfig config = configSupplier.get();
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

  private String getPlayerIp(Player player) {
    InetSocketAddress addr = player.getAddress();
    if (addr != null && addr.getAddress() != null) {
      return IpPolicy.exact(addr.getAddress());
    }
    return "127.0.0.1";
  }

  @Override
  public List<String> onTabComplete(
      CommandSender sender, Command command, String alias, String[] args) {
    return Collections.emptyList();
  }
}
