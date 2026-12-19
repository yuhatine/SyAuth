package com.syauth.platform.paper.auth;

import com.syauth.core.network.NetworkMessageCodec;
import com.syauth.core.network.NetworkMessageCodec.Message;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Paper-side sender of signed session notifications to the Velocity proxy.
 *
 * <p>Messages are only sent when a shared secret is configured and the player is online. The shared
 * database remains authoritative, so losing a message (proxy absent, player offline) degrades to
 * database polling, never to an unauthenticated grant.
 */
public final class VelocityMessageBridge implements NetworkMessageBridge {

  private final Plugin plugin;
  private final Supplier<String> sharedSecret;

  /**
   * Creates the bridge.
   *
   * @param plugin owning plugin (channel registration)
   * @param sharedSecret current shared secret supplier (empty string disables sending)
   */
  public VelocityMessageBridge(Plugin plugin, Supplier<String> sharedSecret) {
    this.plugin = Objects.requireNonNull(plugin, "plugin cannot be null");
    this.sharedSecret = Objects.requireNonNull(sharedSecret, "sharedSecret cannot be null");
  }

  /** Registers the outgoing plugin message channel. */
  public void registerChannel() {
    plugin
        .getServer()
        .getMessenger()
        .registerOutgoingPluginChannel(plugin, NetworkMessageCodec.CHANNEL);
  }

  /** Unregisters the outgoing plugin message channel. */
  public void unregisterChannel() {
    try {
      plugin
          .getServer()
          .getMessenger()
          .unregisterOutgoingPluginChannel(plugin, NetworkMessageCodec.CHANNEL);
    } catch (Throwable ignored) {
      // best-effort unregistration
    }
  }

  @Override
  public void sendSessionCreated(UUID playerUuid, long accountId, long expiresAtMillis) {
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

  @Override
  public void sendSessionRevoked(UUID playerUuid, String reason) {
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
    String secret = sharedSecret.get();
    if (secret == null || secret.isEmpty()) {
      return;
    }
    Player player = Bukkit.getPlayer(message.playerUuid());
    if (player == null || !player.isOnline()) {
      return;
    }
    try {
      byte[] data = NetworkMessageCodec.encode(message, secret);
      player.sendPluginMessage(plugin, NetworkMessageCodec.CHANNEL, data);
    } catch (Throwable ignored) {
      // A missing proxy or unregistered channel must never affect authentication state.
    }
  }
}
