package com.swiftlogin.core.antibot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Manages anti-bot captcha code challenges.
 *
 * <p>Generates alphanumeric codes using an unambiguous alphabet and provides case-insensitive,
 * constant-time verification with attempt limiting and TTL expiry.
 */
public final class ChallengeService {

  public static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

  public sealed interface Result {
    record Passed() implements Result {}

    record Wrong(int remainingAttempts) implements Result {}

    record TooMany() implements Result {}

    record Expired() implements Result {}

    record NotPending() implements Result {}
  }

  private static final class ChallengeEntry {
    private final String code;
    private final Instant expiresAt;
    private int remainingAttempts;

    ChallengeEntry(String code, Instant expiresAt, int remainingAttempts) {
      this.code = code;
      this.expiresAt = expiresAt;
      this.remainingAttempts = remainingAttempts;
    }

    @Override
    public String toString() {
      return "ChallengeEntry[code=[REDACTED], expiresAt="
          + expiresAt
          + ", remainingAttempts="
          + remainingAttempts
          + "]";
    }
  }

  private final Clock clock;
  private final SecureRandom random;
  private final int codeLength;
  private final int ttlSeconds;
  private final int maxAttempts;

  private final ConcurrentMap<String, ChallengeEntry> pendingChallenges = new ConcurrentHashMap<>();

  public ChallengeService(
      Clock clock, SecureRandom random, int codeLength, int ttlSeconds, int maxAttempts) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.random = random != null ? random : new SecureRandom();
    this.codeLength = codeLength > 0 ? codeLength : 5;
    this.ttlSeconds = ttlSeconds > 0 ? ttlSeconds : 30;
    this.maxAttempts = maxAttempts > 0 ? maxAttempts : 3;
  }

  /**
   * Generates and starts a new challenge for the given username key.
   *
   * @param nameKey normalized player username
   * @return generated challenge code
   */
  public String start(String nameKey) {
    if (nameKey == null || nameKey.isBlank()) {
      throw new IllegalArgumentException("nameKey cannot be blank");
    }
    String key = nameKey.toLowerCase(Locale.ROOT);
    char[] chars = new char[codeLength];
    for (int i = 0; i < codeLength; i++) {
      int idx = random.nextInt(ALPHABET.length());
      chars[i] = ALPHABET.charAt(idx);
    }
    String code = new String(chars);
    Instant expiresAt = clock.instant().plusSeconds(ttlSeconds);
    pendingChallenges.put(key, new ChallengeEntry(code, expiresAt, maxAttempts));
    return code;
  }

  /**
   * Evaluates a player's submitted challenge code.
   *
   * @param nameKey normalized player username
   * @param input user-provided code
   * @return evaluation result
   */
  public Result submit(String nameKey, String input) {
    if (nameKey == null || nameKey.isBlank()) {
      return new Result.NotPending();
    }
    String key = nameKey.toLowerCase(Locale.ROOT);
    ChallengeEntry entry = pendingChallenges.get(key);
    if (entry == null) {
      return new Result.NotPending();
    }

    synchronized (entry) {
      Instant now = clock.instant();
      if (now.isAfter(entry.expiresAt)) {
        pendingChallenges.remove(key, entry);
        return new Result.Expired();
      }

      boolean matched = isConstantTimeMatch(input, entry.code);
      if (matched) {
        pendingChallenges.remove(key, entry);
        return new Result.Passed();
      }

      entry.remainingAttempts--;
      if (entry.remainingAttempts <= 0) {
        pendingChallenges.remove(key, entry);
        return new Result.TooMany();
      }

      return new Result.Wrong(entry.remainingAttempts);
    }
  }

  /**
   * Checks if an active, non-expired challenge is pending for the player.
   *
   * @param nameKey normalized player username
   * @return true if challenge is pending and active
   */
  public boolean isPending(String nameKey) {
    if (nameKey == null || nameKey.isBlank()) {
      return false;
    }
    String key = nameKey.toLowerCase(Locale.ROOT);
    ChallengeEntry entry = pendingChallenges.get(key);
    if (entry == null) {
      return false;
    }
    return !clock.instant().isAfter(entry.expiresAt);
  }

  /**
   * Retrieves the current pending code for the player if one is active.
   *
   * @param nameKey normalized player username
   * @return pending code or empty
   */
  public Optional<String> codeFor(String nameKey) {
    if (nameKey == null || nameKey.isBlank()) {
      return Optional.empty();
    }
    String key = nameKey.toLowerCase(Locale.ROOT);
    ChallengeEntry entry = pendingChallenges.get(key);
    if (entry == null) {
      return Optional.empty();
    }
    if (clock.instant().isAfter(entry.expiresAt)) {
      return Optional.empty();
    }
    return Optional.of(entry.code);
  }

  /**
   * Checks whether a challenge exists and has expired. If expired, removes it and returns true.
   *
   * @param nameKey normalized player username
   * @return true if an expired challenge was removed
   */
  public boolean isExpired(String nameKey) {
    if (nameKey == null || nameKey.isBlank()) {
      return false;
    }
    String key = nameKey.toLowerCase(Locale.ROOT);
    ChallengeEntry entry = pendingChallenges.get(key);
    if (entry == null) {
      return false;
    }
    if (clock.instant().isAfter(entry.expiresAt)) {
      pendingChallenges.remove(key, entry);
      return true;
    }
    return false;
  }

  /**
   * Cancels any pending challenge for the player.
   *
   * @param nameKey normalized player username
   */
  public void cancel(String nameKey) {
    if (nameKey != null) {
      pendingChallenges.remove(nameKey.toLowerCase(Locale.ROOT));
    }
  }

  /** Purges all expired challenges. */
  public void purgeExpired() {
    Instant now = clock.instant();
    pendingChallenges.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt));
  }

  public int pendingCount() {
    return pendingChallenges.size();
  }

  private static boolean isConstantTimeMatch(String input, String expected) {
    if (input == null || expected == null) {
      return false;
    }
    String normalizedInput = input.trim().toUpperCase(Locale.ROOT);
    byte[] a = normalizedInput.getBytes(StandardCharsets.UTF_8);
    byte[] b = expected.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
    return MessageDigest.isEqual(a, b);
  }
}
