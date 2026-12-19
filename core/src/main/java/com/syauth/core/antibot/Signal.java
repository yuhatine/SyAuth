package com.swiftlogin.core.antibot;

import java.util.Objects;

/** A triggered risk signal with an associated point value. */
public record Signal(String code, int points) {
  public Signal {
    Objects.requireNonNull(code, "code cannot be null");
  }
}
