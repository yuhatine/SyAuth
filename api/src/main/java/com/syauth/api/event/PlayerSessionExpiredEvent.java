package com.syauth.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the main thread when a player's session expires and the player is returned
 * to the unauthenticated state.
 */
public final class PlayerSessionExpiredEvent extends Event {

  private static final HandlerList HANDLERS = new HandlerList();

  private final Player player;
  private final long expiredAt;

  /**
   * Constructs a new event.
   *
   * @param player affected player
   * @param expiredAt session expiration epoch milliseconds
   */
  public PlayerSessionExpiredEvent(Player player, long expiredAt) {
    this.player = Objects.requireNonNull(player, "player cannot be null");
    this.expiredAt = expiredAt;
  }

  public Player getPlayer() {
    return player;
  }

  public long getExpiredAt() {
    return expiredAt;
  }

  @Override
  public HandlerList getHandlers() {
    return HANDLERS;
  }

  public static HandlerList getHandlerList() {
    return HANDLERS;
  }
}
