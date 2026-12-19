package com.swiftlogin.core.account;

/**
 * Account data for inserting a new registered account.
 *
 * @param nameLower normalized username (lower-cased with Locale.ROOT)
 * @param realName exact-case username as provided by player
 * @param passwordHash Argon2id PHC string
 * @param registeredAt UTC epoch timestamp in milliseconds
 * @param registeredIp registration IP address, or null if privacy disabled
 */
public record NewAccount(
    String nameLower,
    String realName,
    String passwordHash,
    long registeredAt,
    String registeredIp) {}
