package com.swiftlogin.core.crypto;

/**
 * Parameters for Argon2id password hashing.
 *
 * @param memoryKib memory cost in kibibytes
 * @param iterations number of passes
 * @param parallelism degree of parallelism (lanes)
 * @param saltLength length of random salt in bytes (default 16)
 * @param hashLength length of output hash in bytes (default 32)
 */
public record HashParams(
    int memoryKib, int iterations, int parallelism, int saltLength, int hashLength) {

  public static final int DEFAULT_SALT_LENGTH = 16;
  public static final int DEFAULT_HASH_LENGTH = 32;

  public HashParams {
    if (memoryKib <= 0) {
      throw new IllegalArgumentException("memoryKib must be positive");
    }
    if (iterations <= 0) {
      throw new IllegalArgumentException("iterations must be positive");
    }
    if (parallelism <= 0) {
      throw new IllegalArgumentException("parallelism must be positive");
    }
    if (saltLength <= 0) {
      throw new IllegalArgumentException("saltLength must be positive");
    }
    if (hashLength <= 0) {
      throw new IllegalArgumentException("hashLength must be positive");
    }
    if (memoryKib < 8 * parallelism) {
      throw new IllegalArgumentException(
          "memoryKib must be at least 8 * parallelism (got "
              + memoryKib
              + ", parallelism "
              + parallelism
              + ")");
    }
  }

  public HashParams(int memoryKib, int iterations, int parallelism) {
    this(memoryKib, iterations, parallelism, DEFAULT_SALT_LENGTH, DEFAULT_HASH_LENGTH);
  }
}
