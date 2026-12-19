package com.swiftlogin.platform.paper;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VersionParser {

  private static final Pattern VERSION_PATTERN = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

  private VersionParser() {}

  public static Optional<ParsedVersion> parse(String versionString) {
    if (versionString == null || versionString.isEmpty()) {
      return Optional.empty();
    }
    Matcher matcher = VERSION_PATTERN.matcher(versionString.trim());
    if (!matcher.find()) {
      return Optional.empty();
    }
    try {
      int major = Integer.parseInt(matcher.group(1));
      int minor = Integer.parseInt(matcher.group(2));
      String patchGroup = matcher.group(3);
      OptionalInt patch =
          patchGroup != null ? OptionalInt.of(Integer.parseInt(patchGroup)) : OptionalInt.empty();
      return Optional.of(new ParsedVersion(major, minor, patch));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }
}
