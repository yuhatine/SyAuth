package com.swiftlogin.core.account;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Loads and validates passwords against a set of disallowed common passwords. */
public final class PasswordBlacklist {

  private PasswordBlacklist() {}

  /**
   * Loads a password blacklist from the provided input stream.
   *
   * <p>Processing: lower-case, trim, drop blank entries, drop entries that contain whitespace,
   * remove duplicates.
   *
   * @param in input stream to read
   * @return immutable set of lower-cased common passwords
   * @throws IOException if an I/O error occurs
   */
  public static Set<String> load(InputStream in) throws IOException {
    Objects.requireNonNull(in, "InputStream cannot be null");
    Set<String> set = new HashSet<>();
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        String trimmed = line.trim().toLowerCase(Locale.ROOT);
        if (!trimmed.isEmpty() && !containsWhitespace(trimmed)) {
          set.add(trimmed);
        }
      }
    }
    return Set.copyOf(set);
  }

  private static boolean containsWhitespace(String s) {
    for (int i = 0; i < s.length(); i++) {
      if (Character.isWhitespace(s.charAt(i))) {
        return true;
      }
    }
    return false;
  }
}
