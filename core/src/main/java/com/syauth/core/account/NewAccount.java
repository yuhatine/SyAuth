package com.syauth.core.account;

/**
 * Account data for inserting a new registered account.
 *
 * @param nameLower normalized username (lower-cased with Locale.ROOT)
 * @param realName exact-case username as provided by player
 * @param passwordHash Argon2id PHC string
 * @param registeredAt UTC epoch timestamp in milliseconds
 * @param registeredIp registration IP address, or null if privacy disabled
 * @param uuid platform identity bound to this account, or null for Java accounts
 * @param platform account provenance, or null for legacy Java accounts
 */
public record NewAccount(
    String nameLower,
    String realName,
    String passwordHash,
    long registeredAt,
    String registeredIp,
    String uuid,
    AccountPlatform platform) {

  /** Standard Java account constructor without identity metadata. */
  public NewAccount(
      String nameLower,
      String realName,
      String passwordHash,
      long registeredAt,
      String registeredIp) {
    this(nameLower, realName, passwordHash, registeredAt, registeredIp, null, null);
  }
}
