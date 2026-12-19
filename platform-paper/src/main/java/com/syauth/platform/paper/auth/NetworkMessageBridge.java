package com.syauth.platform.paper.auth;

import java.util.UUID;

/**
 * Optional notification bridge to the Velocity proxy.
 *
 * <p>Correctness of authentication state never depends on these messages: the shared database is
 * authoritative and is polled. The bridge only reduces latency (immediate logout/expiry
 * propagation). Implementations must only be used when a shared secret is configured.
 */
public interface NetworkMessageBridge {

  /**
   * Notifies the proxy that a session was created for a player identity.
   *
   * @param playerUuid player identity UUID
   * @param accountId internal account id
   * @param expiresAtMillis session expiration epoch milliseconds
   */
  void sendSessionCreated(UUID playerUuid, long accountId, long expiresAtMillis);

  /**
   * Notifies the proxy that a session was revoked.
   *
   * @param playerUuid player identity UUID
   * @param reason fixed reason code
   */
  void sendSessionRevoked(UUID playerUuid, String reason);
}
