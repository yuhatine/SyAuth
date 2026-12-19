package com.swiftlogin.platform.paper.guard;

import com.swiftlogin.platform.paper.message.MessageService;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerLoginEvent;

/**
 * Listener that rejects all player connections when the plugin enters a fail-closed state.
 *
 * <p>Registered at the lowest priority so connections are refused before other plugins process
 * them.
 */
public final class FailClosedGuard implements Listener {

  private static final String DEFAULT_FALLBACK_MESSAGE =
      "Authentication service is temporarily unavailable. Please try again later.";

  private final MessageService messageService;

  public FailClosedGuard(MessageService messageService) {
    this.messageService = messageService;
  }

  public Component getUnavailableMessage() {
    if (messageService != null) {
      try {
        return messageService.render("error.unavailable");
      } catch (Exception ignored) {
        // Fall back to hard-coded English string if message rendering fails.
      }
    }
    return Component.text(DEFAULT_FALLBACK_MESSAGE);
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onAsyncPlayerPreLogin(AsyncPlayerPreLoginEvent event) {
    Objects.requireNonNull(event, "event cannot be null");
    event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, getUnavailableMessage());
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onPlayerLogin(PlayerLoginEvent event) {
    Objects.requireNonNull(event, "event cannot be null");
    event.disallow(PlayerLoginEvent.Result.KICK_OTHER, getUnavailableMessage());
  }
}
