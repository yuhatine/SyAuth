package com.syauth.core.network;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signed, versioned, timestamped, nonced message format for proxy/backend communication.
 *
 * <p>Wire format (big-endian):
 *
 * <pre>
 * 1  byte  version (1)
 * 1  byte  type (1 = SESSION_CREATED, 2 = SESSION_REVOKED)
 * 8  bytes timestampMillis
 * 8  bytes nonce
 * 16 bytes player UUID
 * 8  bytes account id
 * 8  bytes session expiry millis
 * 1  byte  reason length (0..64)
 * n  bytes reason UTF-8
 * 32 bytes HMAC-SHA256 over all preceding bytes using the shared secret
 * </pre>
 *
 * <p>Decoding rejects a wrong version, a malformed length, a timestamp outside the allowed skew
 * window, or a MAC mismatch (compared in constant time). Nonce replay protection is provided by
 * {@link ReplayGuard}. The shared secret itself is never transmitted.
 */
public final class NetworkMessageCodec {

  /** Plugin messaging channel used between Velocity and Paper backends. */
  public static final String CHANNEL = "syauth:v1";

  public static final byte VERSION = 1;
  public static final byte TYPE_SESSION_CREATED = 1;
  public static final byte TYPE_SESSION_REVOKED = 2;
  public static final long MAX_CLOCK_SKEW_MILLIS = 60_000L;
  private static final int MAC_LENGTH = 32;
  private static final int MAX_REASON_LENGTH = 64;

  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private NetworkMessageCodec() {}

  /**
   * Immutable network message payload.
   *
   * @param type message type
   * @param timestampMillis creation timestamp
   * @param nonce random single-use value
   * @param playerUuid player identity UUID
   * @param accountId internal account id (0 when unknown)
   * @param expiresAtMillis session expiration epoch milliseconds (0 for revoked messages)
   * @param reason fixed reason code (may be empty)
   */
  public record Message(
      byte type,
      long timestampMillis,
      long nonce,
      UUID playerUuid,
      long accountId,
      long expiresAtMillis,
      String reason) {

    public Message {
      Objects.requireNonNull(playerUuid, "playerUuid cannot be null");
      reason = reason == null ? "" : reason;
    }
  }

  /**
   * Encodes and signs a message.
   *
   * @param message message payload
   * @param secret shared secret (must not be empty)
   * @return encoded bytes ready for plugin messaging
   */
  public static byte[] encode(Message message, String secret) {
    Objects.requireNonNull(message, "message cannot be null");
    requireSecret(secret);
    byte[] reasonBytes = message.reason().getBytes(StandardCharsets.UTF_8);
    if (reasonBytes.length > MAX_REASON_LENGTH) {
      throw new IllegalArgumentException("reason too long");
    }

    int bodyLength = 1 + 1 + 8 + 8 + 16 + 8 + 8 + 1 + reasonBytes.length;
    ByteBuffer buffer = ByteBuffer.allocate(bodyLength + MAC_LENGTH);
    buffer.put(VERSION);
    buffer.put(message.type());
    buffer.putLong(message.timestampMillis());
    buffer.putLong(message.nonce());
    UUID uuid = message.playerUuid();
    buffer.putLong(uuid.getMostSignificantBits());
    buffer.putLong(uuid.getLeastSignificantBits());
    buffer.putLong(message.accountId());
    buffer.putLong(message.expiresAtMillis());
    buffer.put((byte) reasonBytes.length);
    buffer.put(reasonBytes);

    byte[] body = new byte[bodyLength];
    System.arraycopy(buffer.array(), 0, body, 0, bodyLength);
    buffer.put(hmac(body, secret));
    return buffer.array();
  }

  /**
   * Decodes and authenticates a message.
   *
   * @param data raw bytes received on the channel
   * @param secret shared secret
   * @param nowMillis current epoch milliseconds
   * @return verified message, or empty when the payload is invalid, stale, or unauthenticated
   */
  public static Optional<Message> decodeAndVerify(byte[] data, String secret, long nowMillis) {
    if (data == null || secret == null || secret.isEmpty()) {
      return Optional.empty();
    }
    try {
      int minimum = 1 + 1 + 8 + 8 + 16 + 8 + 8 + 1 + MAC_LENGTH;
      if (data.length < minimum) {
        return Optional.empty();
      }
      int bodyLength = data.length - MAC_LENGTH;
      byte[] body = new byte[bodyLength];
      System.arraycopy(data, 0, body, 0, bodyLength);
      byte[] providedMac = new byte[MAC_LENGTH];
      System.arraycopy(data, bodyLength, providedMac, 0, MAC_LENGTH);
      byte[] expectedMac = hmac(body, secret);
      if (!MessageDigest.isEqual(expectedMac, providedMac)) {
        return Optional.empty();
      }

      ByteBuffer buffer = ByteBuffer.wrap(body);
      byte version = buffer.get();
      if (version != VERSION) {
        return Optional.empty();
      }
      byte type = buffer.get();
      if (type != TYPE_SESSION_CREATED && type != TYPE_SESSION_REVOKED) {
        return Optional.empty();
      }
      long timestamp = buffer.getLong();
      if (Math.abs(nowMillis - timestamp) > MAX_CLOCK_SKEW_MILLIS) {
        return Optional.empty();
      }
      long nonce = buffer.getLong();
      UUID uuid = new UUID(buffer.getLong(), buffer.getLong());
      long accountId = buffer.getLong();
      long expiresAt = buffer.getLong();
      int reasonLength = buffer.get() & 0xFF;
      if (reasonLength > MAX_REASON_LENGTH || buffer.remaining() != reasonLength) {
        return Optional.empty();
      }
      byte[] reasonBytes = new byte[reasonLength];
      buffer.get(reasonBytes);
      String reason = new String(reasonBytes, StandardCharsets.UTF_8);
      return Optional.of(new Message(type, timestamp, nonce, uuid, accountId, expiresAt, reason));
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * Generates a random nonce.
   *
   * @return random 64-bit nonce
   */
  public static long randomNonce() {
    return SECURE_RANDOM.nextLong();
  }

  private static byte[] hmac(byte[] body, String secret) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return mac.doFinal(body);
    } catch (Exception e) {
      throw new IllegalStateException("HmacSHA256 unavailable", e);
    }
  }

  private static void requireSecret(String secret) {
    if (secret == null || secret.isEmpty()) {
      throw new IllegalArgumentException("shared secret must not be empty");
    }
  }
}
