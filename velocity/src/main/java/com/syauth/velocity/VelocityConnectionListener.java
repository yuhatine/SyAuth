package com.syauth.velocity;

import com.syauth.core.auth.SessionRecord;
import com.syauth.core.network.NetworkMessageCodec;
import com.syauth.core.network.NetworkMessageCodec.Message;
import com.syauth.core.network.ReplayGuard;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

/**
 * Velocity listeners implementing the authentication gate, server-switch protection and signed
 * message ingestion. Backend servers independently re-verify sessions through the shared database.
 */
final class VelocityConnectionListener {

  private final ProxyServer proxy;
  private final VelocityConfig config;
  private final AuthStateCache cache;
  private final Function<UUID, CompletableFuture<Optional<SessionRecord>>> sessionLookup;
  private final NetworkMessagesBridge messages;
  private final Logger logger;
  private final ReplayGuard replayGuard = new ReplayGuard();

  VelocityConnectionListener(
      ProxyServer proxy,
      VelocityConfig config,
      AuthStateCache cache,
      Function<UUID, CompletableFuture<Optional<SessionRecord>>> sessionLookup,
      NetworkMessagesBridge messages,
      Logger logger) {
    this.proxy = proxy;
    this.config = config;
    this.cache = cache;
    this.sessionLookup = sessionLookup;
    this.messages = messages;
    this.logger = logger;
  }

  @Subscribe
  public void onPostLogin(PostLoginEvent event) {
    UUID uuid = event.getPlayer().getUniqueId();
    cache.put(uuid, AuthStateCache.State.UNKNOWN, 0L, System.currentTimeMillis());
    if (!config.hasAuthenticationServer()) {
      return;
    }
    sessionLookup
        .apply(uuid)
        .thenAccept(
            found ->
                cache.put(
                    uuid,
                    found.isPresent()
                        ? AuthStateCache.State.AUTHENTICATED
                        : AuthStateCache.State.UNAUTHENTICATED,
                    found.map(SessionRecord::expiresAt).orElse(0L),
                    System.currentTimeMillis()))
        .exceptionally(
            ex -> {
              cache.put(
                  uuid, AuthStateCache.State.VALIDATION_FAILED, 0L, System.currentTimeMillis());
              logger.warn(
                  "Session validation failed for {} ({})",
                  event.getPlayer().getUsername(),
                  ex.getMessage());
              return null;
            });
  }

  @Subscribe
  public void onChooseInitialServer(PlayerChooseInitialServerEvent event) {
    UUID uuid = event.getPlayer().getUniqueId();
    if (config.hasAuthenticationServer() && !cache.isAuthenticated(uuid)) {
      proxy.getServer(config.authenticationServer()).ifPresent(event::setInitialServer);
    }
  }

  @Subscribe
  public void onServerPreConnect(ServerPreConnectEvent event) {
    UUID uuid = event.getPlayer().getUniqueId();
    String target = event.getOriginalServer().getServerInfo().getName();
    boolean targetAuth = target.equalsIgnoreCase(config.authenticationServer());
    boolean targetAllowedBeforeAuth =
        config.allowedServersBeforeAuthentication().stream()
            .anyMatch(s -> s.equalsIgnoreCase(target));
    boolean knownAuthenticated = cache.isAuthenticated(uuid);
    boolean validationFailed = cache.get(uuid).state() == AuthStateCache.State.VALIDATION_FAILED;

    ServerGate.Decision decision =
        ServerGate.evaluate(
            knownAuthenticated,
            validationFailed,
            targetAuth,
            targetAllowedBeforeAuth,
            config.blockUnauthenticatedServerSwitch(),
            config.disconnectOnProxyAuthFailure(),
            config.hasAuthenticationServer());

    switch (decision) {
      case REDIRECT_AUTH_SERVER -> {
        Optional<RegisteredServer> authServer = proxy.getServer(config.authenticationServer());
        if (authServer.isPresent()) {
          event.setResult(ServerPreConnectEvent.ServerResult.allowed(authServer.get()));
        } else {
          event.setResult(ServerPreConnectEvent.ServerResult.denied());
          event
              .getPlayer()
              .disconnect(
                  Component.text("SyAuth: no authentication server is available on this network."));
        }
      }
      case DENY -> {
        event.setResult(ServerPreConnectEvent.ServerResult.denied());
        event
            .getPlayer()
            .disconnect(
                Component.text("SyAuth: your session could not be validated. Please reconnect."));
      }
      default -> {
        // Allowed: refresh the cached state asynchronously so revocations propagate without
        // waiting for the periodic revalidation task.
        if (!validationFailed) {
          sessionLookup
              .apply(uuid)
              .thenAccept(
                  found ->
                      cache.put(
                          uuid,
                          found.isPresent()
                              ? AuthStateCache.State.AUTHENTICATED
                              : AuthStateCache.State.UNAUTHENTICATED,
                          found.map(SessionRecord::expiresAt).orElse(0L),
                          System.currentTimeMillis()))
              .exceptionally(
                  ex -> {
                    cache.put(
                        uuid,
                        AuthStateCache.State.VALIDATION_FAILED,
                        0L,
                        System.currentTimeMillis());
                    return null;
                  });
        }
      }
    }
  }

  @Subscribe
  public void onServerPostConnect(ServerPostConnectEvent event) {
    // No side effects needed; diagnostics only.
  }

  @Subscribe
  public void onDisconnect(DisconnectEvent event) {
    cache.remove(event.getPlayer().getUniqueId());
  }

  @Subscribe
  public void onPluginMessage(PluginMessageEvent event) {
    if (!NetworkMessageCodec.CHANNEL.equals(event.getIdentifier().getId())) {
      return;
    }
    // Only backend servers may send on this channel. A client-originated message can never carry
    // a valid HMAC and is dropped unconditionally; handled() stops further proxy forwarding.
    if (!(event.getSource() instanceof ServerConnection)) {
      event.setResult(PluginMessageEvent.ForwardResult.handled());
      return;
    }
    event.setResult(PluginMessageEvent.ForwardResult.handled());

    if (!config.messagingEnabled()) {
      return;
    }
    Optional<Message> message =
        NetworkMessageCodec.decodeAndVerify(
            event.getData(), config.sharedSecret(), System.currentTimeMillis());
    if (message.isEmpty()) {
      logger.warn(
          "Rejected unsigned or malformed network message on {}", NetworkMessageCodec.CHANNEL);
      return;
    }
    Message payload = message.get();
    if (!replayGuard.accept(payload.nonce(), System.currentTimeMillis())) {
      logger.warn("Rejected replayed network message on {}", NetworkMessageCodec.CHANNEL);
      return;
    }

    if (payload.type() == NetworkMessageCodec.TYPE_SESSION_CREATED) {
      cache.put(
          payload.playerUuid(),
          AuthStateCache.State.AUTHENTICATED,
          payload.expiresAtMillis(),
          System.currentTimeMillis());
    } else if (payload.type() == NetworkMessageCodec.TYPE_SESSION_REVOKED) {
      cache.put(
          payload.playerUuid(),
          AuthStateCache.State.UNAUTHENTICATED,
          0L,
          System.currentTimeMillis());
      proxy
          .getPlayer(payload.playerUuid())
          .ifPresent(
              player -> {
                if (config.blockUnauthenticatedServerSwitch() && config.hasAuthenticationServer()) {
                  proxy
                      .getServer(config.authenticationServer())
                      .ifPresent(
                          server ->
                              player
                                  .createConnectionRequest(server)
                                  .connect()
                                  .thenAccept(
                                      result -> {
                                        if (!result.isSuccessful()) {
                                          player.disconnect(
                                              Component.text(
                                                  "SyAuth: your session was revoked. Please log"
                                                      + " in again."));
                                        }
                                      }));
                }
              });
    }
  }
}
