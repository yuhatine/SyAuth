package com.swiftlogin.platform.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuthCommandValidatorsTest {

  @Test
  void registerValidationWithoutConfirmation() {
    assertEquals(
        AuthCommandValidators.RegisterArgResult.MISSING_PASSWORD,
        AuthCommandValidators.validateRegisterArgs(new String[0], false));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.MISSING_PASSWORD,
        AuthCommandValidators.validateRegisterArgs(new String[] {""}, false));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.VALID,
        AuthCommandValidators.validateRegisterArgs(new String[] {"Secret123"}, false));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.VALID,
        AuthCommandValidators.validateRegisterArgs(new String[] {"Secret123", "extra"}, false));
  }

  @Test
  void registerValidationWithConfirmation() {
    assertEquals(
        AuthCommandValidators.RegisterArgResult.MISSING_PASSWORD,
        AuthCommandValidators.validateRegisterArgs(new String[0], true));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.MISSING_CONFIRMATION,
        AuthCommandValidators.validateRegisterArgs(new String[] {"Secret123"}, true));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.MISSING_CONFIRMATION,
        AuthCommandValidators.validateRegisterArgs(new String[] {"Secret123", ""}, true));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.PASSWORDS_DONT_MATCH,
        AuthCommandValidators.validateRegisterArgs(
            new String[] {"Secret123", "DifferentSecret"}, true));
    assertEquals(
        AuthCommandValidators.RegisterArgResult.VALID,
        AuthCommandValidators.validateRegisterArgs(new String[] {"Secret123", "Secret123"}, true));
  }

  @Test
  void loginArgsValidation() {
    assertFalse(AuthCommandValidators.validateLoginArgs(new String[0]));
    assertFalse(AuthCommandValidators.validateLoginArgs(new String[] {""}));
    assertTrue(AuthCommandValidators.validateLoginArgs(new String[] {"password"}));
    assertTrue(AuthCommandValidators.validateLoginArgs(new String[] {"password", "extra"}));
  }

  @Test
  void changePasswordArgsValidation() {
    assertFalse(AuthCommandValidators.validateChangePasswordArgs(new String[0]));
    assertFalse(AuthCommandValidators.validateChangePasswordArgs(new String[] {"old"}));
    assertFalse(AuthCommandValidators.validateChangePasswordArgs(new String[] {"old", ""}));
    assertTrue(AuthCommandValidators.validateChangePasswordArgs(new String[] {"old", "new"}));
  }

  @Test
  void unregisterArgsValidation() {
    assertFalse(AuthCommandValidators.validateUnregisterArgs(new String[0]));
    assertFalse(AuthCommandValidators.validateUnregisterArgs(new String[] {""}));
    assertTrue(AuthCommandValidators.validateUnregisterArgs(new String[] {"password"}));
  }

  @Test
  void messageTemplatesNeverContainPasswordOrHashPlaceholders() throws Exception {
    for (String lang : List.of("en.yml", "id.yml")) {
      try (InputStream in = getClass().getClassLoader().getResourceAsStream("lang/" + lang)) {
        if (in == null) {
          throw new IllegalStateException("Missing language resource: " + lang);
        }
        String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        assertFalse(
            content.contains("{password}"),
            "Language file " + lang + " contains prohibited placeholder {password}");
        assertFalse(
            content.contains("{hash}"),
            "Language file " + lang + " contains prohibited placeholder {hash}");
      }
    }
  }
}
