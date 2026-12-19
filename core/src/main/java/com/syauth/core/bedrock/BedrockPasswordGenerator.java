package com.syauth.core.bedrock;

import java.security.SecureRandom;

/**
 * Generates internal credentials for automatically registered Bedrock accounts.
 *
 * <p>The generated password is handed directly to the hashing pipeline, zeroed after use, and is
 * never logged or exposed. The alphabet excludes ambiguous glyphs ({@code 0/O/1/l/I}) so an
 * administrator who ever needs to read a value aloud cannot transpose characters.
 */
public final class BedrockPasswordGenerator {

  static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

  private static final int MIN_LENGTH = 16;
  private static final int MAX_LENGTH = 64;

  private final SecureRandom random = new SecureRandom();

  /**
   * Generates a random password of the requested length.
   *
   * @param length requested length; clamped to the range 16..64
   * @return newly allocated character array, owned by the caller
   */
  public char[] generate(int length) {
    int effective = Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, length));
    char[] password = new char[effective];
    for (int i = 0; i < effective; i++) {
      password[i] = ALPHABET.charAt(random.nextInt(ALPHABET.length()));
    }
    return password;
  }

  /**
   * Generates a random password using the default length.
   *
   * @return newly allocated character array, owned by the caller
   */
  public char[] generate() {
    return generate(32);
  }

  /**
   * Returns the configured length clamped to the generator's supported range.
   *
   * @param requested configured length
   * @return effective length used for generation
   */
  public static int effectiveLength(int requested) {
    return Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, requested));
  }

  /**
   * Validates that a configured length is within the supported range.
   *
   * @param length configured length
   * @return true when the length can be used as-is
   */
  public static boolean isValidLength(int length) {
    return length >= MIN_LENGTH && length <= MAX_LENGTH;
  }
}
