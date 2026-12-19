package com.syauth.platform.paper.bedrock;

import java.util.Optional;
import java.util.UUID;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

/**
 * Floodgate-backed bridge. This class is only instantiated by {@link FloodgateBridgeFactory} after
 * confirming that the Floodgate API classes are present, and it exposes no Floodgate types in its
 * signatures so that Java-only servers never load them.
 */
final class FloodgateApiBridge implements FloodgateBridge {

  @Override
  public boolean isAvailable() {
    return true;
  }

  @Override
  public boolean isFloodgateId(UUID uuid) {
    if (uuid == null) {
      return false;
    }
    try {
      FloodgateApi api = FloodgateApi.getInstance();
      return api != null && api.isFloodgateId(uuid);
    } catch (Throwable t) {
      return false;
    }
  }

  @Override
  public Optional<BedrockIdentity> identity(UUID playerId, String serverName) {
    if (playerId == null) {
      return Optional.empty();
    }
    try {
      FloodgateApi api = FloodgateApi.getInstance();
      if (api == null || !api.isFloodgatePlayer(playerId)) {
        return Optional.empty();
      }
      FloodgatePlayer floodgatePlayer = api.getPlayer(playerId);
      String name = serverName;
      if (name == null || name.isBlank()) {
        name = floodgatePlayer != null ? floodgatePlayer.getJavaUsername() : null;
      }
      if (name == null || name.isBlank()) {
        return Optional.empty();
      }
      String xuid = floodgatePlayer != null ? floodgatePlayer.getXuid() : null;
      return Optional.of(new BedrockIdentity(playerId, name, xuid));
    } catch (Throwable t) {
      return Optional.empty();
    }
  }
}
