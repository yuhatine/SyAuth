package com.swiftlogin.core.account;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NameValidatorTest {

  private final NameValidator validator = new NameValidator("^[A-Za-z0-9_]{3,16}$");

  @Test
  void acceptsValidMinecraftUsernames() {
    assertTrue(validator.isValid("Steve"));
    assertTrue(validator.isValid("Alex_123"));
    assertTrue(validator.isValid("notch"));
    assertTrue(validator.isValid("player_name_16c"));
  }

  @Test
  void rejectsInvalidUsernames() {
    assertFalse(validator.isValid(null));
    assertFalse(validator.isValid(""));
    assertFalse(validator.isValid("   "));
    assertFalse(validator.isValid("ab")); // too short (< 3)
    assertFalse(validator.isValid("this_name_is_way_too_long_17")); // too long (> 16)
    assertFalse(validator.isValid("Steve!")); // invalid character
    assertFalse(validator.isValid("Steve Player")); // space
  }
}
