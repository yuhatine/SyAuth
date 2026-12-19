package com.syauth.platform.paper.bedrock;

import java.util.Optional;
import java.util.UUID;

/**
 * Abstraction over the Floodgate 2.x API.
 *
 * <p>Implementations must never let a Floodgate failure escape: any missing plugin, uninitialized
 * API, or unexpected exception degrades to "not a Floodgate player" (fail closed).
 */
public interface FloodgateBridge {

  /**
   * Returns whether the Floodgate API is present and usable.
   *
   * @return true when Floodgate is available
   */
  boolean isAvailable();

  /**
   * Checks whether the given UUID belongs to a genuinely Floodgate-verified Bedrock connection.
   *
   * <p>Safe to call during {@code AsyncPlayerPreLoginEvent}; never relies on usernames or prefixes.
   *
   * @param uuid player UUID
   * @return true only when Floodgate confirms the UUID is a Floodgate player/ID
   */
  boolean isFloodgateId(UUID uuid);

  /**
   * Resolves the verified Bedrock identity for a joined player.
   *
   * @param playerId player UUID
   * @param serverName visible username reported by the server
   * @return verified identity, or empty when the player is not a Floodgate player or lookup fails
   */
  Optional<BedrockIdentity> identity(UUID playerId, String serverName);
}
