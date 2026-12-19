package com.syauth.platform.paper.bedrock;

import java.util.Objects;
import java.util.UUID;

/**
 * Verified Bedrock identity as reported by Floodgate.
 *
 * @param playerId the player's server UUID (Floodgate-derived v2 UUID for Bedrock players)
 * @param name visible username as seen by the server (may include the Floodgate prefix)
 * @param xuid Xbox Live XUID reported by Floodgate, or null if unavailable
 */
public record BedrockIdentity(UUID playerId, String name, String xuid) {

  public BedrockIdentity {
    Objects.requireNonNull(playerId, "playerId cannot be null");
    Objects.requireNonNull(name, "name cannot be null");
  }
}
