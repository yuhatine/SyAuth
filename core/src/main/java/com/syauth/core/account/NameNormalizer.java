package com.swiftlogin.core.account;

import java.util.Locale;
import java.util.Objects;

/** Utility for normalizing player names to lookup keys. */
public final class NameNormalizer {

  private NameNormalizer() {}

  /**
   * Normalizes a player name to a lower-cased lookup key using {@link Locale#ROOT}.
   *
   * @param name player name
   * @return lower-cased name key
   */
  public static String toKey(String name) {
    Objects.requireNonNull(name, "name cannot be null");
    return name.toLowerCase(Locale.ROOT);
  }
}
