package com.swiftlogin.platform.paper.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PreLoginCacheTest {

  private static class MutableClock extends Clock {
    private Instant current;

    MutableClock(Instant start) {
      this.current = start;
    }

    void advanceSeconds(long seconds) {
      this.current = current.plusSeconds(seconds);
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current;
    }
  }

  @Test
  void putAndConsumeSession() {
    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    PreLoginCache cache = new PreLoginCache(clock);
    UUID uuid = UUID.randomUUID();

    cache.put(uuid, "Steve", true);
    assertEquals(1, cache.size());

    Optional<PreLoginCache.PreLoginSession> retrieved = cache.consume(uuid);
    assertTrue(retrieved.isPresent());
    assertEquals("Steve", retrieved.get().name());
    assertTrue(retrieved.get().registered());

    // Once consumed, it is no longer in cache
    assertTrue(cache.consume(uuid).isEmpty());
  }

  @Test
  void sessionExpiresAfterThirtySeconds() {
    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    PreLoginCache cache = new PreLoginCache(clock);
    UUID uuid = UUID.randomUUID();

    cache.put(uuid, "Alex", false);

    // Advance 31 seconds
    clock.advanceSeconds(31);

    assertTrue(cache.consume(uuid).isEmpty());
    assertTrue(cache.get(uuid).isEmpty());
  }

  @Test
  void cleanUpRemovesExpiredSessions() {
    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    PreLoginCache cache = new PreLoginCache(clock);
    UUID u1 = UUID.randomUUID();
    UUID u2 = UUID.randomUUID();

    cache.put(u1, "Player1", true);
    clock.advanceSeconds(20);
    cache.put(u2, "Player2", false);

    clock.advanceSeconds(15); // u1 is at 35s (expired), u2 is at 15s (valid)
    cache.cleanUp();

    assertEquals(1, cache.size());
    assertTrue(cache.get(u1).isEmpty());
    assertTrue(cache.get(u2).isPresent());
  }
}
