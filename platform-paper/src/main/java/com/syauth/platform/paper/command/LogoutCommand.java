package com.swiftlogin.platform.paper.command;

import com.swiftlogin.core.account.NameNormalizer;
import com.swiftlogin.core.audit.AuditType;
import com.swiftlogin.core.auth.AuthStateRegistry;
import com.swiftlogin.core.net.IpPolicy;
import com.swiftlogin.platform.paper.auth.PlayerAuthCoordinator;
import com.swiftlogin.platform.paper.message.MessageService;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/** Handles player /logout command execution. */
public final class LogoutCommand implements CommandExecutor, TabCompleter {

  private final AuthStateRegistry authStateRegistry;
  private final PlayerAuthCoordinator coordinator;
  private final MessageService messageService;

  public LogoutCommand(
      AuthStateRegistry authStateRegistry,
      PlayerAuthCoordinator coordinator,
      MessageService messageService) {
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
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

    coordinator.invalidateSession(player.getName());
    coordinator.recordAudit(
        AuditType.LOGOUT, NameNormalizer.toKey(player.getName()), getPlayerIp(player), null);
    coordinator.setUnauthenticatedRegistered(player);
    messageService.send(player, "auth.logout-success");
    return true;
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
