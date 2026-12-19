package com.swiftlogin.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class PhcFormatTest {

  @Test
  void encodeAndDecodeRoundtrip() {
    HashParams params = new HashParams(64, 2, 1, 16, 32);
    byte[] salt = new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    byte[] hash = new byte[32];
    for (int i = 0; i < 32; i++) {
      hash[i] = (byte) (i + 1);
    }

    String encoded = PhcFormat.encode(params, salt, hash);
    assertTrue(encoded.startsWith("$argon2id$v=19$m=64,t=2,p=1$"));

    Optional<ParsedHash> decodedOpt = PhcFormat.decode(encoded);
    assertTrue(decodedOpt.isPresent());
    ParsedHash decoded = decodedOpt.get();

    assertEquals(64, decoded.params().memoryKib());
    assertEquals(2, decoded.params().iterations());
    assertEquals(1, decoded.params().parallelism());
    assertArrayEquals(salt, decoded.salt());
    assertArrayEquals(hash, decoded.hash());
  }

  @Test
  void decodeRejectsDisallowedAlgorithms() {
    assertFalse(PhcFormat.decode("$argon2i$v=19$m=64,t=2,p=1$c2FsdA$aGFzaA").isPresent());
    assertFalse(PhcFormat.decode("$argon2d$v=19$m=64,t=2,p=1$c2FsdA$aGFzaA").isPresent());
    assertFalse(PhcFormat.decode("$bcrypt$v=19$m=64,t=2,p=1$c2FsdA$aGFzaA").isPresent());
  }

  @Test
  void decodeRejectsDisallowedVersions() {
    assertFalse(PhcFormat.decode("$argon2id$v=16$m=64,t=2,p=1$c2FsdA$aGFzaA").isPresent());
    assertFalse(PhcFormat.decode("$argon2id$v=18$m=64,t=2,p=1$c2FsdA$aGFzaA").isPresent());
    assertFalse(PhcFormat.decode("$argon2id$v=20$m=64,t=2,p=1$c2FsdA$aGFzaA").isPresent());
  }

  @Test
  void decodeRejectsParametersOverCeiling() {
    // Memory ceiling 262144 KiB
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=262145,t=2,p=1$c2FsdA$aGFzaA").isPresent());
    // Iterations ceiling 20
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=64,t=21,p=1$c2FsdA$aGFzaA").isPresent());
    // Parallelism ceiling 16
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=1024,t=2,p=17$c2FsdA$aGFzaA").isPresent());
    // Memory < 8 * parallelism
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=10,t=2,p=2$c2FsdA$aGFzaA").isPresent());
  }

  @Test
  void decodeRejectsMalformedStringsWithoutThrowing() {
    assertFalse(PhcFormat.decode(null).isPresent());
    assertFalse(PhcFormat.decode("").isPresent());
    assertFalse(PhcFormat.decode("not-a-hash").isPresent());
    assertFalse(PhcFormat.decode("$argon2id").isPresent());
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=64").isPresent());
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=NaN,t=2,p=1$salt$hash").isPresent());
    assertFalse(PhcFormat.decode("$argon2id$v=19$m=64,t=2,p=1$invalid!!!base64$hash").isPresent());
  }
}
