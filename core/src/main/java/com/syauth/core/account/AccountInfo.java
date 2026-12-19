package com.swiftlogin.core.account;

/**
 * Public administrative information summary for an account.
 *
 * @param realName exact-case username as registered
 * @param registeredAt UTC epoch timestamp in milliseconds
 * @param lastLoginAt UTC epoch timestamp of last login, or null if never logged in
 * @param lastIp last login IP, or null if privacy disabled or never logged in
 */
public record AccountInfo(String realName, long registeredAt, Long lastLoginAt, String lastIp) {}
