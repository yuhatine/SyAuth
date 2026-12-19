package com.syauth.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the main thread after a centralized cross-server session is created for an
 * authenticated player.
 */
public final class PlayerSessionCreatedEvent extends Event {

  private static final HandlerList HANDLERS = new HandlerList();

  private final Player player;
  private final long accountId;
  private final long expiresAt;
  private final AuthMethod method;

  /**
   * Constructs a new event.
   *
   * @param player authenticated player
   * @param accountId internal account id
   * @param expiresAt session expiration epoch milliseconds
   * @param method authentication method that created the session
   */
  public PlayerSessionCreatedEvent(
      Player player, long accountId, long expiresAt, AuthMethod method) {
    this.player = Objects.requireNonNull(player, "player cannot be null");
    this.accountId = accountId;
    this.expiresAt = expiresAt;
    this.method = Objects.requireNonNull(method, "method cannot be null");
  }

  public Player getPlayer() {
    return player;
  }

  public long getAccountId() {
    return accountId;
  }

  public long getExpiresAt() {
    return expiresAt;
  }

  public AuthMethod getMethod() {
    return method;
  }

  @Override
  public HandlerList getHandlers() {
    return HANDLERS;
  }

  public static HandlerList getHandlerList() {
    return HANDLERS;
  }
}
