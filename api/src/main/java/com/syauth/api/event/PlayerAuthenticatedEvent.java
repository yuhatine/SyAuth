package com.syauth.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the server main thread immediately after a player transitions to the
 * {@code AUTHENTICATED} state.
 *
 * <p>This event is informative and not cancellable.
 */
public final class PlayerAuthenticatedEvent extends Event {

  private static final HandlerList HANDLERS = new HandlerList();

  private final Player player;
  private final AuthMethod method;

  /**
   * Constructs a new {@link PlayerAuthenticatedEvent}.
   *
   * @param player authenticated player
   * @param method method by which player authenticated
   */
  public PlayerAuthenticatedEvent(Player player, AuthMethod method) {
    this.player = Objects.requireNonNull(player, "player cannot be null");
    this.method = Objects.requireNonNull(method, "method cannot be null");
  }

  /**
   * Returns the player who was authenticated.
   *
   * @return authenticated player
   */
  public Player getPlayer() {
    return player;
  }

  /**
   * Returns the authentication method used.
   *
   * @return authentication method
   */
  public AuthMethod getMethod() {
    return method;
  }

  /**
   * Returns whether the player authenticated through Floodgate Bedrock identity verification.
   *
   * <p>Equivalent to {@code getMethod()} being {@link AuthMethod#BEDROCK_AUTO_LOGIN} or {@link
   * AuthMethod#BEDROCK_AUTO_REGISTER}.
   *
   * @return true when authenticated via verified Bedrock auto-authentication
   */
  public boolean isBedrock() {
    return method == AuthMethod.BEDROCK_AUTO_LOGIN || method == AuthMethod.BEDROCK_AUTO_REGISTER;
  }

  @Override
  public HandlerList getHandlers() {
    return HANDLERS;
  }

  /**
   * Returns the static handler list for this event.
   *
   * @return static handler list
   */
  public static HandlerList getHandlerList() {
    return HANDLERS;
  }
}
