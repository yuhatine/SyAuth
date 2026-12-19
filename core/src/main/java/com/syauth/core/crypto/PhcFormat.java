package com.swiftlogin.core.crypto;

import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * Encodes and decodes password hashes in standard PHC string format for Argon2id.
 *
 * <p>Format: {@code $argon2id$v=19$m=<kib>,t=<iter>,p=<par>$<salt-b64>$<hash-b64>} using unpadded
 * Base64.
 */
public final class PhcFormat {

  public static final int MAX_MEMORY_KIB = 262144;
  public static final int MAX_ITERATIONS = 20;
  public static final int MAX_PARALLELISM = 16;

  private static final String ALGORITHM_ID = "argon2id";
  private static final String VERSION_ID = "v=19";

  private PhcFormat() {}

  /**
   * Encodes parameters, salt, and hash into a PHC string.
   *
   * @param params Argon2id parameters
   * @param salt raw salt bytes
   * @param hash raw hash bytes
   * @return formatted PHC string
   */
  public static String encode(HashParams params, byte[] salt, byte[] hash) {
    Objects.requireNonNull(params, "params cannot be null");
    Objects.requireNonNull(salt, "salt cannot be null");
    Objects.requireNonNull(hash, "hash cannot be null");

    Base64.Encoder encoder = Base64.getEncoder().withoutPadding();
    return "$"
        + ALGORITHM_ID
        + "$"
        + VERSION_ID
        + "$m="
        + params.memoryKib()
        + ",t="
        + params.iterations()
        + ",p="
        + params.parallelism()
        + "$"
        + encoder.encodeToString(salt)
        + "$"
        + encoder.encodeToString(hash);
  }

  /**
   * Decodes a PHC string into its parameters and raw byte components.
   *
   * @param phc PHC-formatted string
   * @return decoded hash if valid and within parameter ceilings, or empty
   */
  public static Optional<ParsedHash> decode(String phc) {
    if (phc == null || phc.isBlank()) {
      return Optional.empty();
    }

    String[] parts = phc.split("\\$");
    // Standard split on "$argon2id$v=19$m=...,t=...,p=...$salt$hash" produces 6 elements:
    // ["", "argon2id", "v=19", "m=...,t=...,p=...", "salt", "hash"]
    if (parts.length != 6 || !parts[0].isEmpty()) {
      return Optional.empty();
    }

    if (!ALGORITHM_ID.equals(parts[1])) {
      return Optional.empty();
    }

    if (!VERSION_ID.equals(parts[2])) {
      return Optional.empty();
    }

    int memoryKib = -1;
    int iterations = -1;
    int parallelism = -1;

    String[] paramPairs = parts[3].split(",");
    for (String pair : paramPairs) {
      int eqIdx = pair.indexOf('=');
      if (eqIdx <= 0 || eqIdx >= pair.length() - 1) {
        return Optional.empty();
      }
      String key = pair.substring(0, eqIdx);
      String valStr = pair.substring(eqIdx + 1);
      int val;
      try {
        val = Integer.parseInt(valStr);
      } catch (NumberFormatException e) {
        return Optional.empty();
      }

      switch (key) {
        case "m" -> memoryKib = val;
        case "t" -> iterations = val;
        case "p" -> parallelism = val;
        default -> {
          return Optional.empty();
        }
      }
    }

    if (memoryKib <= 0 || iterations <= 0 || parallelism <= 0) {
      return Optional.empty();
    }

    // Enforce safety ceilings against malicious database values
    if (memoryKib > MAX_MEMORY_KIB
        || iterations > MAX_ITERATIONS
        || parallelism > MAX_PARALLELISM) {
      return Optional.empty();
    }

    if (memoryKib < 8 * parallelism) {
      return Optional.empty();
    }

    byte[] salt;
    byte[] hash;
    try {
      salt = Base64.getDecoder().decode(parts[4]);
      hash = Base64.getDecoder().decode(parts[5]);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }

    if (salt.length == 0 || hash.length == 0) {
      return Optional.empty();
    }

    try {
      HashParams params =
          new HashParams(memoryKib, iterations, parallelism, salt.length, hash.length);
      return Optional.of(new ParsedHash(params, salt, hash));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
