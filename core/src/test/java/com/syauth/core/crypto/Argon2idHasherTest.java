package com.swiftlogin.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class Argon2idHasherTest {

  private final HashParams fastParams = new HashParams(64, 1, 1, 16, 32);

  @Test
  void hashAndVerifyMatchingPasswordReturnsTrue() {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    char[] password = "SecretPassword123".toCharArray();

    String phc = hasher.hash(password);
    assertTrue(hasher.verify("SecretPassword123".toCharArray(), phc));
  }

  @Test
  void verifyWrongPasswordReturnsFalse() {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    String phc = hasher.hash("CorrectPassword".toCharArray());

    assertFalse(hasher.verify("WrongPassword".toCharArray(), phc));
  }

  @Test
  void samePasswordHashedTwiceProducesDifferentStringsDueToRandomSalt() {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    String phc1 = hasher.hash("SamePassword".toCharArray());
    String phc2 = hasher.hash("SamePassword".toCharArray());

    assertNotEquals(phc1, phc2);
    assertTrue(hasher.verify("SamePassword".toCharArray(), phc1));
    assertTrue(hasher.verify("SamePassword".toCharArray(), phc2));
  }

  @Test
  void needsRehashReturnsTrueWhenParametersDiffer() {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    String phc = hasher.hash("TestPassword".toCharArray());

    assertFalse(hasher.needsRehash(phc));

    // Hasher with different memory parameter
    Argon2idHasher upgradedHasher = new Argon2idHasher(new HashParams(128, 1, 1, 16, 32));
    assertTrue(upgradedHasher.needsRehash(phc));

    // Hasher with different iteration count
    Argon2idHasher moreIterations = new Argon2idHasher(new HashParams(64, 2, 1, 16, 32));
    assertTrue(moreIterations.needsRehash(phc));

    // Malformed or null hash needs rehash
    assertTrue(hasher.needsRehash(null));
    assertTrue(hasher.needsRehash("malformed-hash"));
  }

  @Test
  void verifyHandlesMalformedAndTruncatedPhcGracefully() {
    Argon2idHasher hasher = new Argon2idHasher(fastParams);
    char[] pwd = "password".toCharArray();

    assertFalse(hasher.verify(pwd, null));
    assertFalse(hasher.verify(pwd, ""));
    assertFalse(hasher.verify(pwd, "invalid"));
    assertFalse(hasher.verify(pwd, "$argon2id$v=19$truncated"));
    assertFalse(hasher.verify(null, "$argon2id$v=19$m=64,t=1,p=1$c2FsdA$aGFzaA"));
  }

  @Test
  void matchesRfc9106Section53TestVector() {
    // RFC 9106 Section 5.3: Argon2id Test Vectors
    // Memory: 32 KiB, Passes: 3, Parallelism: 4 lanes, Tag length: 32 bytes
    HashParams rfcParams = new HashParams(32, 3, 4, 16, 32);

    byte[] pwd = new byte[32];
    Arrays.fill(pwd, (byte) 0x01);

    byte[] salt = new byte[16];
    Arrays.fill(salt, (byte) 0x02);

    byte[] secret = new byte[8];
    Arrays.fill(secret, (byte) 0x03);

    byte[] associatedData = new byte[12];
    Arrays.fill(associatedData, (byte) 0x04);

    byte[] actualTag = new byte[32];
    Argon2idHasher.generateBytes(pwd, salt, rfcParams, secret, associatedData, actualTag);

    // Expected Tag from RFC 9106 Section 5.3:
    // 0d 64 0d f5 8d 78 76 6c 08 c0 37 a3 4a 8b 53 c9
    // d0 1e f0 45 2d 75 b6 5e b5 25 20 e9 6b 01 e6 59
    byte[] expectedTag =
        new byte[] {
          (byte) 0x0d, (byte) 0x64, (byte) 0x0d, (byte) 0xf5, (byte) 0x8d, (byte) 0x78, (byte) 0x76,
          (byte) 0x6c, (byte) 0x08, (byte) 0xc0, (byte) 0x37, (byte) 0xa3, (byte) 0x4a, (byte) 0x8b,
          (byte) 0x53, (byte) 0xc9, (byte) 0xd0, (byte) 0x1e, (byte) 0xf0, (byte) 0x45, (byte) 0x2d,
          (byte) 0x75, (byte) 0xb6, (byte) 0x5e, (byte) 0xb5, (byte) 0x25, (byte) 0x20, (byte) 0xe9,
          (byte) 0x6b, (byte) 0x01, (byte) 0xe6, (byte) 0x59
        };

    assertArrayEquals(expectedTag, actualTag);
  }
}
