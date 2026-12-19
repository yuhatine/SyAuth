package com.syauth.core.account;

/**
 * Immutable account record representing a registered player.
 *
 * @param id database primary key
 * @param nameLower normalized username (lower-cased with Locale.ROOT)
 * @param realName exact-case username as registered
 * @param passwordHash Argon2id PHC string
 * @param registeredAt UTC epoch timestamp in milliseconds
 * @param registeredIp registration IP address, or null if IP storing is disabled
 * @param lastLoginAt last successful login UTC epoch timestamp, or null if never logged in
 * @param lastIp last login IP address, or null if IP storing is disabled or never logged in
 * @param uuid platform identity bound to this account (Floodgate UUID for Bedrock accounts), or
 *     null for legacy accounts without identity data
 * @param platform account provenance, or null for legacy rows
 */
public record Account(
    long id,
    String nameLower,
    String realName,
    String passwordHash,
    long registeredAt,
    String registeredIp,
    Long lastLoginAt,
    String lastIp,
    String uuid,
    AccountPlatform platform) {

  /** Legacy-compatible constructor for accounts without identity metadata. */
  public Account(
      long id,
      String nameLower,
      String realName,
      String passwordHash,
      long registeredAt,
      String registeredIp,
      Long lastLoginAt,
      String lastIp) {
    this(
        id,
        nameLower,
        realName,
        passwordHash,
        registeredAt,
        registeredIp,
        lastLoginAt,
        lastIp,
        null,
        null);
  }

  /**
   * Returns whether this account is bound to a verified Bedrock identity.
   *
   * @return true when the account platform is {@link AccountPlatform#BEDROCK}
   */
  public boolean bedrock() {
    return platform == AccountPlatform.BEDROCK;
  }
}
