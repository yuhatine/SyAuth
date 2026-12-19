package com.swiftlogin.core.crypto;

/**
 * Decoded Argon2id hash containing its parameters, salt, and raw hash bytes.
 *
 * @param params Argon2id cost parameters
 * @param salt salt bytes
 * @param hash raw hash bytes
 */
public record ParsedHash(HashParams params, byte[] salt, byte[] hash) {}
