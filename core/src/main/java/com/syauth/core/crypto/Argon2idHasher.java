package com.swiftlogin.core.crypto;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** Implementation of {@link PasswordHasher} using Bouncy Castle lightweight Argon2id generator. */
public final class Argon2idHasher implements PasswordHasher {

  private final HashParams defaultParams;
  private final SecureRandom secureRandom;

  public Argon2idHasher(HashParams defaultParams) {
    this(defaultParams, new SecureRandom());
  }

  public Argon2idHasher(HashParams defaultParams, SecureRandom secureRandom) {
    this.defaultParams = Objects.requireNonNull(defaultParams, "defaultParams cannot be null");
    this.secureRandom = Objects.requireNonNull(secureRandom, "secureRandom cannot be null");
  }

  public HashParams defaultParams() {
    return defaultParams;
  }

  @Override
  public String hash(char[] password) {
    Objects.requireNonNull(password, "password cannot be null");
    byte[] salt = new byte[defaultParams.saltLength()];
    secureRandom.nextBytes(salt);

    byte[] passwordBytes = toUtf8Bytes(password);
    byte[] hash = new byte[defaultParams.hashLength()];
    try {
      generateBytes(passwordBytes, salt, defaultParams, null, null, hash);
      return PhcFormat.encode(defaultParams, salt, hash);
    } finally {
      Arrays.fill(passwordBytes, (byte) 0);
      Arrays.fill(hash, (byte) 0);
    }
  }

  @Override
  public boolean verify(char[] password, String phc) {
    if (password == null || phc == null) {
      return false;
    }
    Optional<ParsedHash> parsedOpt = PhcFormat.decode(phc);
    if (parsedOpt.isEmpty()) {
      return false;
    }

    ParsedHash parsed = parsedOpt.get();
    HashParams params = parsed.params();
    byte[] salt = parsed.salt();
    byte[] expectedHash = parsed.hash();

    byte[] passwordBytes = toUtf8Bytes(password);
    byte[] computedHash = new byte[params.hashLength()];
    try {
      generateBytes(passwordBytes, salt, params, null, null, computedHash);
      return MessageDigest.isEqual(computedHash, expectedHash);
    } catch (Throwable ignored) {
      return false;
    } finally {
      Arrays.fill(passwordBytes, (byte) 0);
      Arrays.fill(computedHash, (byte) 0);
    }
  }

  @Override
  public boolean needsRehash(String phc) {
    if (phc == null) {
      return true;
    }
    Optional<ParsedHash> parsedOpt = PhcFormat.decode(phc);
    if (parsedOpt.isEmpty()) {
      return true;
    }
    HashParams p = parsedOpt.get().params();
    return p.memoryKib() != defaultParams.memoryKib()
        || p.iterations() != defaultParams.iterations()
        || p.parallelism() != defaultParams.parallelism()
        || p.hashLength() != defaultParams.hashLength()
        || p.saltLength() != defaultParams.saltLength();
  }

  static void generateBytes(
      byte[] passwordBytes,
      byte[] salt,
      HashParams params,
      byte[] secret,
      byte[] additional,
      byte[] out) {
    Argon2Parameters.Builder builder =
        new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(params.memoryKib())
            .withIterations(params.iterations())
            .withParallelism(params.parallelism())
            .withSalt(salt);

    if (secret != null && secret.length > 0) {
      builder.withSecret(secret);
    }
    if (additional != null && additional.length > 0) {
      builder.withAdditional(additional);
    }

    Argon2BytesGenerator generator = new Argon2BytesGenerator();
    generator.init(builder.build());
    generator.generateBytes(passwordBytes, out, 0, out.length);
  }

  private static byte[] toUtf8Bytes(char[] password) {
    CharBuffer charBuffer = CharBuffer.wrap(password);
    ByteBuffer byteBuffer = StandardCharsets.UTF_8.encode(charBuffer);
    byte[] bytes = new byte[byteBuffer.remaining()];
    byteBuffer.get(bytes);
    if (byteBuffer.hasArray()) {
      Arrays.fill(byteBuffer.array(), (byte) 0);
    }
    return bytes;
  }
}
