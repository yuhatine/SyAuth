package com.syauth.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the main thread when a player's session is revoked (logout, password
 * change, administrator).
 */
public final class PlayerSessionRevokedEvent extends Event {

  private static final HandlerList HANDLERS = new HandlerList();

  private final Player player;
  private final String reason;

  /**
   * Constructs a new event.
   *
   * @param player affected player
   * @param reason fixed reason code ({@code logout}, {@code password-change}, {@code admin})
   */
  public PlayerSessionRevokedEvent(Player player, String reason) {
    this.player = Objects.requireNonNull(player, "player cannot be null");
    this.reason = Objects.requireNonNull(reason, "reason cannot be null");
  }

  public Player getPlayer() {
    return player;
  }

  public String getReason() {
    return reason;
  }

  @Override
  public HandlerList getHandlers() {
    return HANDLERS;
  }

  public static HandlerList getHandlerList() {
    return HANDLERS;
  }
}
