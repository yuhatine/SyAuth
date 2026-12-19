package com.swiftlogin.platform.paper.listener;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CommandGateTest {

  private final CommandGate gate = new CommandGate(List.of("help", "rules", "/info"));

  @Test
  void allowsStandardLoginAndRegisterCommands() {
    assertTrue(gate.isAllowed("login myPassword"));
    assertTrue(gate.isAllowed("l myPassword"));
    assertTrue(gate.isAllowed("register myPassword myPassword"));
    assertTrue(gate.isAllowed("reg myPassword myPassword"));
  }

  @Test
  void allowsCaptchaAndVerifyCommands() {
    assertTrue(gate.isAllowed("captcha ABCDE"));
    assertTrue(gate.isAllowed("/captcha ABCDE"));
    assertTrue(gate.isAllowed("verify ABCDE"));
    assertTrue(gate.isAllowed("/verify ABCDE"));
    assertTrue(gate.isAllowed("/swiftlogin:captcha ABCDE"));
    assertTrue(gate.isAllowed("/swiftlogin:verify ABCDE"));
    assertTrue(gate.isAllowed("/CAPTCHA ABCDE"));
    assertTrue(gate.isAllowed("/VERIFY ABCDE"));
  }

  @Test
  void allowsLeadingSlashAndDoubleSlash() {
    assertTrue(gate.isAllowed("/login myPassword"));
    assertTrue(gate.isAllowed("//login myPassword"));
    assertTrue(gate.isAllowed("///register myPassword"));
  }

  @Test
  void allowsUppercaseCommands() {
    assertTrue(gate.isAllowed("/LOGIN myPassword"));
    assertTrue(gate.isAllowed("/L myPassword"));
    assertTrue(gate.isAllowed("/REGISTER myPassword"));
    assertTrue(gate.isAllowed("/REG myPassword"));
  }

  @Test
  void allowsSurroundingWhitespace() {
    assertTrue(gate.isAllowed("   /login  myPassword   "));
    assertTrue(gate.isAllowed(" \t /register \t "));
  }

  @Test
  void allowsNamespacedForms() {
    assertTrue(gate.isAllowed("/swiftlogin:login myPassword"));
    assertTrue(gate.isAllowed("/swiftlogin:l myPassword"));
    assertTrue(gate.isAllowed("/swiftlogin:register myPassword"));
    assertTrue(gate.isAllowed("/swiftlogin:reg myPassword"));
    assertTrue(gate.isAllowed("/SWIFTLOGIN:LOGIN myPassword"));
  }

  @Test
  void allowsExtraConfiguredCommands() {
    assertTrue(gate.isAllowed("/help"));
    assertTrue(gate.isAllowed("/rules"));
    assertTrue(gate.isAllowed("/info"));
  }

  @Test
  void rejectsPrefixMatchesAndNonAllowedCommands() {
    assertFalse(gate.isAllowed("loginx"));
    assertFalse(gate.isAllowed("/login123"));
    assertFalse(gate.isAllowed("/registerme"));
    assertFalse(gate.isAllowed("/gamemode creative"));
    assertFalse(gate.isAllowed("/msg Steve hello"));
    assertFalse(gate.isAllowed("/me hello"));
    assertFalse(gate.isAllowed("/swiftlogin:admin"));
  }

  @Test
  void rejectsEmptyAndNullInputs() {
    assertFalse(gate.isAllowed(null));
    assertFalse(gate.isAllowed(""));
    assertFalse(gate.isAllowed("   "));
    assertFalse(gate.isAllowed("/"));
    assertFalse(gate.isAllowed("//"));
    assertFalse(gate.isAllowed("///"));
  }
}
