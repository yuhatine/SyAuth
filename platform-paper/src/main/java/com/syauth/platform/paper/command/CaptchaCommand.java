package com.swiftlogin.platform.paper.command;

import com.swiftlogin.core.account.NameNormalizer;
import com.swiftlogin.core.antibot.ChallengeService;
import com.swiftlogin.core.audit.AuditType;
import com.swiftlogin.core.auth.AuthState;
import com.swiftlogin.core.auth.AuthStateRegistry;
import com.swiftlogin.platform.paper.antibot.AntiBotService;
import com.swiftlogin.platform.paper.auth.PlayerAuthCoordinator;
import com.swiftlogin.platform.paper.config.SwiftLoginConfig;
import com.swiftlogin.platform.paper.message.MessageService;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/** Handles /captcha (and /verify) verification challenge submission. */
public final class CaptchaCommand implements CommandExecutor, TabCompleter {

  private final AuthStateRegistry authStateRegistry;
  private final PlayerAuthCoordinator coordinator;
  private final AntiBotService antiBotService;
  private final MessageService messageService;
  private final Supplier<SwiftLoginConfig> configSupplier;

  public CaptchaCommand(
      AuthStateRegistry authStateRegistry,
      PlayerAuthCoordinator coordinator,
      AntiBotService antiBotService,
      MessageService messageService,
      Supplier<SwiftLoginConfig> configSupplier) {
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.antiBotService = Objects.requireNonNull(antiBotService, "antiBotService cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (!(sender instanceof Player player)) {
      messageService.send(sender, "command.player-only");
      return true;
    }

    String nameKey = NameNormalizer.toKey(player.getName());

    if (args.length == 0) {
      if (!antiBotService.challengeService().isPending(nameKey)) {
        messageService.send(player, "challenge.none");
        return true;
      }
      Optional<String> codeOpt = antiBotService.challengeService().codeFor(nameKey);
      if (codeOpt.isPresent()) {
        String code = codeOpt.get();
        int ttl = configSupplier.get().antiBot().challenge().ttlSeconds();
        messageService.send(
            player, "challenge.prompt", Map.of("code", code, "seconds", String.valueOf(ttl)));
        Title title =
            Title.title(
                Component.text(code, NamedTextColor.GOLD),
                Component.text("/captcha " + code, NamedTextColor.YELLOW));
        player.showTitle(title);
      }
      return true;
    }

    String input = args[0];
    ChallengeService.Result result = antiBotService.challengeService().submit(nameKey, input);

    if (result instanceof ChallengeService.Result.Passed) {
      messageService.send(player, "challenge.passed");
      coordinator.resumeTimeout(player.getUniqueId());

      AuthState state = authStateRegistry.get(nameKey).orElse(AuthState.UNAUTHENTICATED_REGISTERED);
      String promptKey =
          (state == AuthState.UNAUTHENTICATED_REGISTERED) ? "prompt.login" : "prompt.register";
      messageService.send(player, promptKey);

      String ip = coordinator.getPlayerIpKey(player).orElse(null);
      coordinator.recordAudit(AuditType.CHALLENGE_PASSED, nameKey, ip, null);
      antiBotService.recordChallengePassed();
      return true;
    }

    if (result instanceof ChallengeService.Result.Wrong wrong) {
      messageService.send(
          player,
          "challenge.wrong",
          Map.of("remaining", String.valueOf(wrong.remainingAttempts())));
      return true;
    }

    if (result instanceof ChallengeService.Result.TooMany
        || result instanceof ChallengeService.Result.Expired) {
      antiBotService.recordChallengeFailed();
      String ip = coordinator.getPlayerIpKey(player).orElse(null);
      coordinator
          .getPlayerIpKey(player)
          .ifPresent(antiBotService.challengeHistory()::recordFailure);

      String reason = (result instanceof ChallengeService.Result.TooMany) ? "too_many" : "expired";
      coordinator.recordAudit(AuditType.CHALLENGE_FAILED, nameKey, ip, "reason=" + reason);

      player.kick(messageService.render("challenge.failed"));
      return true;
    }

    if (result instanceof ChallengeService.Result.NotPending) {
      messageService.send(player, "challenge.none");
      return true;
    }

    return true;
  }

  @Override
  public List<String> onTabComplete(
      CommandSender sender, Command command, String alias, String[] args) {
    return Collections.emptyList();
  }
}
