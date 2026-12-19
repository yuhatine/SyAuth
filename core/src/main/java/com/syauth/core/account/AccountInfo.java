package com.syauth.core.account;

/**
 * Public administrative information summary for an account.
 *
 * @param realName exact-case username as registered
 * @param registeredAt UTC epoch timestamp in milliseconds
 * @param lastLoginAt UTC epoch timestamp of last login, or null if never logged in
 * @param lastIp last login IP, or null if privacy disabled or never logged in
 * @param bedrock whether the account is bound to a verified Bedrock identity
 */
public record AccountInfo(
    String realName, long registeredAt, Long lastLoginAt, String lastIp, boolean bedrock) {

  /** Legacy-compatible constructor for accounts without platform metadata. */
  public AccountInfo(String realName, long registeredAt, Long lastLoginAt, String lastIp) {
    this(realName, registeredAt, lastLoginAt, lastIp, false);
  }
}
