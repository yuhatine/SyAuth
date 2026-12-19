package com.swiftlogin.core.antibot;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Anti-bot heuristic rules evaluating username characteristics. */
public final class NameHeuristics {

  private static final Pattern SERIES_PATTERN = Pattern.compile("^([A-Za-z]{3,})[0-9_]+$");

  private NameHeuristics() {}

  /**
   * Tests if the username matches any of the provided regex patterns. Input longer than 32
   * characters is truncated to 32 characters before evaluation.
   *
   * @param name player username
   * @param patterns list of regex patterns
   * @return true if any pattern matches
   */
  public static boolean matchesAny(String name, List<Pattern> patterns) {
    if (name == null || patterns == null || patterns.isEmpty()) {
      return false;
    }
    String target = name.length() > 32 ? name.substring(0, 32) : name;
    for (Pattern p : patterns) {
      if (p != null && p.matcher(target).find()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Evaluates if the name is digit-heavy: length at least 8 and at least 60% of characters are
   * digits.
   *
   * @param name player username
   * @return true if digit-heavy
   */
  public static boolean digitHeavy(String name) {
    if (name == null || name.length() < 8) {
      return false;
    }
    int len = name.length();
    int digits = 0;
    for (int i = 0; i < len; i++) {
      char ch = name.charAt(i);
      if (ch >= '0' && ch <= '9') {
        digits++;
      }
    }
    return (digits * 100) >= (len * 60);
  }

  /**
   * Extracts a bot series key from a name: lower-cased leading letters (at least 3 letters, total
   * length at least 4) when followed only by digits and underscores.
   *
   * <p>For example, {@code Bot_123} and {@code bot456} both yield {@code bot}.
   *
   * @param name player username
   * @return series key if matched, or empty
   */
  public static Optional<String> seriesKey(String name) {
    if (name == null || name.length() < 4) {
      return Optional.empty();
    }
    Matcher m = SERIES_PATTERN.matcher(name);
    if (m.matches()) {
      return Optional.of(m.group(1).toLowerCase(Locale.ROOT));
    }
    return Optional.empty();
  }
}
