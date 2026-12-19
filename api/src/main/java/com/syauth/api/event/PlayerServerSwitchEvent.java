package com.syauth.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the main thread when a player arrives on this server instance after a join
 * or network server switch, with the authentication state resolved from the centralized session
 * store.
 */
public final class PlayerServerSwitchEvent extends Event {

  private static final HandlerList HANDLERS = new HandlerList();

  private final Player player;
  private final String serverName;
  private final boolean authenticated;
  private final Long sessionExpiresAt;

  /**
   * Constructs a new event.
   *
   * @param player joining player
   * @param serverName name of the server the player arrived on
   * @param authenticated whether the player was authenticated via a persistent session
   * @param sessionExpiresAt session expiration epoch milliseconds, or null when not
   *     session-authenticated
   */
  public PlayerServerSwitchEvent(
      Player player, String serverName, boolean authenticated, Long sessionExpiresAt) {
    this.player = Objects.requireNonNull(player, "player cannot be null");
    this.serverName = Objects.requireNonNull(serverName, "serverName cannot be null");
    this.authenticated = authenticated;
    this.sessionExpiresAt = sessionExpiresAt;
  }

  public Player getPlayer() {
    return player;
  }

  public String getServerName() {
    return serverName;
  }

  public boolean isAuthenticated() {
    return authenticated;
  }

  public Long getSessionExpiresAt() {
    return sessionExpiresAt;
  }

  @Override
  public HandlerList getHandlers() {
    return HANDLERS;
  }

  public static HandlerList getHandlerList() {
    return HANDLERS;
  }
}
