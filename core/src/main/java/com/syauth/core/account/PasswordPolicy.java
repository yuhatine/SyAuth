package com.swiftlogin.core.account;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Validates password complexity without keeping persistent string copies of credentials. */
public final class PasswordPolicy {

  private final int minLength;
  private final int maxLength;
  private final boolean rejectNameSubstring;
  private final boolean blacklistEnabled;
  private final Set<String> blacklist;

  public PasswordPolicy(int minLength, int maxLength) {
    this(minLength, maxLength, false, false, Set.of());
  }

  public PasswordPolicy(
      int minLength,
      int maxLength,
      boolean rejectNameSubstring,
      boolean blacklistEnabled,
      Set<String> blacklist) {
    if (minLength <= 0) {
      throw new IllegalArgumentException("minLength must be positive");
    }
    if (maxLength < minLength) {
      throw new IllegalArgumentException("maxLength must be at least minLength");
    }
    this.minLength = minLength;
    this.maxLength = maxLength;
    this.rejectNameSubstring = rejectNameSubstring;
    this.blacklistEnabled = blacklistEnabled;
    this.blacklist = blacklist != null ? blacklist : Set.of();
  }

  public int minLength() {
    return minLength;
  }

  public int maxLength() {
    return maxLength;
  }

  public boolean rejectNameSubstring() {
    return rejectNameSubstring;
  }

  public boolean blacklistEnabled() {
    return blacklistEnabled;
  }

  public Set<String> blacklist() {
    return blacklist;
  }

  /**
   * Checks a password candidate against complexity constraints and user identity.
   *
   * @param name username to test against
   * @param password raw password characters
   * @return issue if violation detected, or empty if valid
   */
  public Optional<PasswordIssue> check(String name, char[] password) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(password, "password cannot be null");

    if (password.length < minLength) {
      return Optional.of(PasswordIssue.TOO_SHORT);
    }
    if (password.length > maxLength) {
      return Optional.of(PasswordIssue.TOO_LONG);
    }

    for (char c : password) {
      if (Character.isWhitespace(c)) {
        return Optional.of(PasswordIssue.CONTAINS_WHITESPACE);
      }
    }

    if (name.length() == password.length) {
      boolean matches = true;
      for (int i = 0; i < name.length(); i++) {
        if (Character.toLowerCase(name.charAt(i)) != Character.toLowerCase(password[i])) {
          matches = false;
          break;
        }
      }
      if (matches) {
        return Optional.of(PasswordIssue.SAME_AS_NAME);
      }
    }

    String passLower = null;
    if (rejectNameSubstring && name.length() >= 3) {
      passLower = new String(password).toLowerCase(Locale.ROOT);
      if (passLower.contains(name.toLowerCase(Locale.ROOT))) {
        return Optional.of(PasswordIssue.CONTAINS_NAME);
      }
    }

    if (password.length > 0) {
      boolean allSame = true;
      char first = password[0];
      for (int i = 1; i < password.length; i++) {
        if (password[i] != first) {
          allSame = false;
          break;
        }
      }
      if (allSame) {
        return Optional.of(PasswordIssue.REPEATED_CHARACTER);
      }
    }

    if (blacklistEnabled && !blacklist.isEmpty()) {
      if (passLower == null) {
        passLower = new String(password).toLowerCase(Locale.ROOT);
      }
      if (blacklist.contains(passLower)) {
        return Optional.of(PasswordIssue.COMMON_PASSWORD);
      }
    }

    return Optional.empty();
  }
}
