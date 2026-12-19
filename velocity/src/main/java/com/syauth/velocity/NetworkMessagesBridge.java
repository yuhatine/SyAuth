package com.syauth.velocity;

import com.syauth.core.network.NetworkMessageCodec;
import com.syauth.core.network.NetworkMessageCodec.Message;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.util.UUID;
import org.slf4j.Logger;

/**
 * Sends signed session notifications to the proxy through plugin messaging. Correctness never
 * depends on these messages (the shared database is authoritative); they only reduce latency.
 */
final class NetworkMessagesBridge {

  /** Channel identifier registered with the proxy. */
  static final MinecraftChannelIdentifier CHANNEL =
      MinecraftChannelIdentifier.create("syauth", "v1");

  private final ProxyServer proxy;
  private final String sharedSecret;
  private final Logger logger;

  NetworkMessagesBridge(ProxyServer proxy, String sharedSecret, Logger logger) {
    this.proxy = proxy;
    this.sharedSecret = sharedSecret;
    this.logger = logger;
  }

  /** Called when a backend reports a newly created session. */
  void onSessionCreated(UUID playerUuid, long accountId, long expiresAtMillis) {
    send(
        new Message(
            NetworkMessageCodec.TYPE_SESSION_CREATED,
            System.currentTimeMillis(),
            NetworkMessageCodec.randomNonce(),
            playerUuid,
            accountId,
            expiresAtMillis,
            ""));
  }

  /** Called when a backend reports a revoked session. */
  void onSessionRevoked(UUID playerUuid, String reason) {
    send(
        new Message(
            NetworkMessageCodec.TYPE_SESSION_REVOKED,
            System.currentTimeMillis(),
            NetworkMessageCodec.randomNonce(),
            playerUuid,
            0L,
            0L,
            reason));
  }

  private void send(Message message) {
    if (sharedSecret == null || sharedSecret.isEmpty()) {
      return;
    }
    try {
      byte[] data = NetworkMessageCodec.encode(message, sharedSecret);
      proxy.getAllPlayers().stream()
          .filter(p -> p.getUniqueId().equals(message.playerUuid()))
          .findFirst()
          .ifPresent(p -> p.sendPluginMessage(CHANNEL, data));
    } catch (Throwable t) {
      logger.warn("Failed to send network session message: {}", t.getMessage());
    }
  }
}
