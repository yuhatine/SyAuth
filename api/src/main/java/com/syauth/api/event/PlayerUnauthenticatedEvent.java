package com.syauth.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the main thread when an authenticated player returns to the
 * unauthenticated state.
 */
public final class PlayerUnauthenticatedEvent extends Event {

  private static final HandlerList HANDLERS = new HandlerList();

  private final Player player;
  private final String reason;

  /**
   * Constructs a new event.
   *
   * @param player affected player
   * @param reason reason code ({@code logout}, {@code session-expired}, {@code session-revoked})
   */
  public PlayerUnauthenticatedEvent(Player player, String reason) {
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
