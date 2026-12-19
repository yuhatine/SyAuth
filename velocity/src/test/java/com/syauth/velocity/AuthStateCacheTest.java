package com.syauth.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuthStateCacheTest {

  private static final UUID PLAYER = UUID.randomUUID();

  @Test
  void defaultsToUnknown() {
    AuthStateCache cache = new AuthStateCache();
    assertEquals(AuthStateCache.State.UNKNOWN, cache.get(PLAYER).state());
    assertFalse(cache.isAuthenticated(PLAYER));
  }

  @Test
  void tracksAuthenticatedAndExpiredSessions() {
    AuthStateCache cache = new AuthStateCache();
    long now = System.currentTimeMillis();
    cache.put(PLAYER, AuthStateCache.State.AUTHENTICATED, now + 60_000L, now);
    assertTrue(cache.isAuthenticated(PLAYER));

    cache.put(PLAYER, AuthStateCache.State.AUTHENTICATED, now - 1L, now);
    assertFalse(cache.isAuthenticated(PLAYER), "expired cache entries are never trusted");

    cache.put(PLAYER, AuthStateCache.State.UNAUTHENTICATED, 0L, now);
    assertFalse(cache.isAuthenticated(PLAYER));

    cache.put(PLAYER, AuthStateCache.State.VALIDATION_FAILED, 0L, now);
    assertEquals(AuthStateCache.State.VALIDATION_FAILED, cache.get(PLAYER).state());
  }

  @Test
  void removeForgetsConnection() {
    AuthStateCache cache = new AuthStateCache();
    cache.put(
        PLAYER,
        AuthStateCache.State.AUTHENTICATED,
        System.currentTimeMillis() + 1000L,
        System.currentTimeMillis());
    cache.remove(PLAYER);
    assertEquals(AuthStateCache.State.UNKNOWN, cache.get(PLAYER).state());
    assertEquals(0, cache.size());
  }

  @Test
  void messagingChannelMatchesCodecChannel() {
    assertEquals(
        com.syauth.core.network.NetworkMessageCodec.CHANNEL, NetworkMessagesBridge.CHANNEL.getId());
    assertEquals("syauth:v1", MinecraftChannelIdentifier.create("syauth", "v1").getId());
  }
}
