package com.swiftlogin.core.account;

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
 */
public record Account(
    long id,
    String nameLower,
    String realName,
    String passwordHash,
    long registeredAt,
    String registeredIp,
    Long lastLoginAt,
    String lastIp) {}
