package com.syauth.core.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.network.NetworkMessageCodec.Message;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NetworkMessageCodecTest {

  private static final String SECRET = "unit-test-shared-secret-0123456789";
  private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

  private static Message created(long now, long nonce) {
    return new Message(
        NetworkMessageCodec.TYPE_SESSION_CREATED, now, nonce, PLAYER, 42L, now + 1_800_000L, "");
  }

  @Test
  void roundTripCreatedAndRevokedMessages() {
    long now = 1_700_000_000_000L;
    Message created = created(now, 1234L);
    Optional<Message> decoded =
        NetworkMessageCodec.decodeAndVerify(
            NetworkMessageCodec.encode(created, SECRET), SECRET, now);
    assertTrue(decoded.isPresent());
    assertEquals(created, decoded.get());

    Message revoked =
        new Message(NetworkMessageCodec.TYPE_SESSION_REVOKED, now, 5678L, PLAYER, 0L, 0L, "logout");
    Optional<Message> decodedRevoked =
        NetworkMessageCodec.decodeAndVerify(
            NetworkMessageCodec.encode(revoked, SECRET), SECRET, now);
    assertTrue(decodedRevoked.isPresent());
    assertEquals("logout", decodedRevoked.get().reason());
  }

  @Test
  void rejectsWrongSecret() {
    long now = 1_700_000_000_000L;
    byte[] data = NetworkMessageCodec.encode(created(now, 1L), SECRET);
    assertTrue(
        NetworkMessageCodec.decodeAndVerify(data, "different-secret-0123456789", now).isEmpty());
  }

  @Test
  void rejectsTamperedPayload() {
    long now = 1_700_000_000_000L;
    byte[] data = NetworkMessageCodec.encode(created(now, 2L), SECRET);
    byte[] tampered = data.clone();
    tampered[5] ^= 0x01;
    assertTrue(NetworkMessageCodec.decodeAndVerify(tampered, SECRET, now).isEmpty());
  }

  @Test
  void rejectsStaleAndFutureTimestamps() {
    long now = 1_700_000_000_000L;
    byte[] stale =
        NetworkMessageCodec.encode(
            created(now - NetworkMessageCodec.MAX_CLOCK_SKEW_MILLIS - 1, 3L), SECRET);
    assertTrue(NetworkMessageCodec.decodeAndVerify(stale, SECRET, now).isEmpty());

    byte[] future =
        NetworkMessageCodec.encode(
            created(now + NetworkMessageCodec.MAX_CLOCK_SKEW_MILLIS + 1, 4L), SECRET);
    assertTrue(NetworkMessageCodec.decodeAndVerify(future, SECRET, now).isEmpty());
  }

  @Test
  void rejectsShortDataAndEmptySecret() {
    assertTrue(NetworkMessageCodec.decodeAndVerify(new byte[3], SECRET, 0L).isEmpty());
    assertTrue(
        NetworkMessageCodec.decodeAndVerify(
                NetworkMessageCodec.encode(created(0L, 5L), SECRET), "", 0L)
            .isEmpty());
    assertTrue(NetworkMessageCodec.decodeAndVerify(null, SECRET, 0L).isEmpty());
  }

  @Test
  void rejectsOversizedReasonOnEncode() {
    Message message =
        new Message(
            NetworkMessageCodec.TYPE_SESSION_REVOKED, 0L, 6L, PLAYER, 0L, 0L, "x".repeat(200));
    assertThrows(IllegalArgumentException.class, () -> NetworkMessageCodec.encode(message, SECRET));
  }

  @Test
  void replayGuardAcceptsOnceAndPrunesOldNonces() {
    ReplayGuard guard = new ReplayGuard(1_000L);
    long now = 10_000L;
    assertTrue(guard.accept(7L, now));
    assertFalse(guard.accept(7L, now), "duplicate nonce must be rejected");
    assertTrue(guard.accept(8L, now));
    assertEquals(2, guard.size());
    // After the retention window the old nonces are forgotten (their timestamps would also fail).
    assertTrue(guard.accept(7L, now + 5_000L));
  }

  @Test
  void encodedPayloadNeverContainsTheSecret() {
    long now = 1_700_000_000_000L;
    byte[] data = NetworkMessageCodec.encode(created(now, 9L), SECRET);
    String asText = new String(data, java.nio.charset.StandardCharsets.ISO_8859_1);
    assertFalse(asText.contains(SECRET));
    // Every encoding is exactly deterministic length for the same reason length.
    assertArrayEquals(data, NetworkMessageCodec.encode(created(now, 9L), SECRET));
  }
}
