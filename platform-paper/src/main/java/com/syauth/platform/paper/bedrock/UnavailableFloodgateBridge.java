package com.syauth.platform.paper.bedrock;

import java.util.Optional;
import java.util.UUID;

/** Fail-closed bridge used when Floodgate is not installed or its API cannot be loaded. */
public final class UnavailableFloodgateBridge implements FloodgateBridge {

  @Override
  public boolean isAvailable() {
    return false;
  }

  @Override
  public boolean isFloodgateId(UUID uuid) {
    return false;
  }

  @Override
  public Optional<BedrockIdentity> identity(UUID playerId, String serverName) {
    return Optional.empty();
  }
}
