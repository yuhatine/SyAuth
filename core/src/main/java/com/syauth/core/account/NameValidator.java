package com.swiftlogin.core.account;

import java.util.Objects;
import java.util.regex.Pattern;

/** Validates username format against a compiled regular expression. */
public final class NameValidator {

  private final Pattern pattern;

  public NameValidator(Pattern pattern) {
    this.pattern = Objects.requireNonNull(pattern, "pattern cannot be null");
  }

  public NameValidator(String regex) {
    this(Pattern.compile(Objects.requireNonNull(regex, "regex cannot be null")));
  }

  public boolean isValid(String name) {
    if (name == null || name.isBlank()) {
      return false;
    }
    return pattern.matcher(name).matches();
  }
}
