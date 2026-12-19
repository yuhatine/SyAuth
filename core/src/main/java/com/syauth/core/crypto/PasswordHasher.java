package com.swiftlogin.core.crypto;

/** Service interface for hashing and verifying passwords using Argon2id. */
public interface PasswordHasher {

  /**
   * Hashes a password into an Argon2id PHC string.
   *
   * @param password raw password characters
   * @return formatted PHC hash string
   */
  String hash(char[] password);

  /**
   * Verifies a password against an Argon2id PHC string in constant time.
   *
   * @param password raw password characters
   * @param phc PHC hash string to verify against
   * @return true if password matches and hash is valid, false otherwise
   */
  boolean verify(char[] password, String phc);

  /**
   * Determines if a stored hash needs to be recomputed due to updated configuration parameters.
   *
   * @param phc stored PHC string
   * @return true if parameters differ from current defaults or if hash is malformed
   */
  boolean needsRehash(String phc);
}
