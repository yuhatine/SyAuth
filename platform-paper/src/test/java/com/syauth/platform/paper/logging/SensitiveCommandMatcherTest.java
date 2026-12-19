package com.swiftlogin.platform.paper.logging;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SensitiveCommandMatcherTest {

  @Test
  void matchesAllSensitiveCommandsAndAliases() {
    assertTrue(
        SensitiveCommandMatcher.isSensitive("Steve issued server command: /login mySecret123"));
    assertTrue(SensitiveCommandMatcher.isSensitive("Steve issued server command: /l mySecret123"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive("Alex issued server command: /register Pass1 Pass1"));
    assertTrue(SensitiveCommandMatcher.isSensitive("Alex issued server command: /reg Pass1 Pass1"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Steve issued server command: /changepassword old new"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive("Steve issued server command: /changepass old new"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Steve issued server command: /unregister mySecret123"));
  }

  @Test
  void matchesUppercaseAndNamespacedCommands() {
    assertTrue(
        SensitiveCommandMatcher.isSensitive("Steve issued server command: /LOGIN mySecret123"));
    assertTrue(SensitiveCommandMatcher.isSensitive("Steve issued server command: /REG Pass1"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Steve issued server command: /swiftlogin:login mySecret123"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Steve issued server command: /SWIFTLOGIN:REGISTER Pass1"));
  }

  @Test
  void matchesAdminChangePasswordCommand() {
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /swiftlogin changepassword Steve newPass"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /swiftlogin:swiftlogin changepassword Steve newPass"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /swiftlogin CHANGEPASS Steve newPass"));
  }

  @Test
  void matchesSloginAliasChangePasswordSpellings() {
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /slogin changepassword Steve x"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /SLOGIN changepassword Steve x"));
    assertTrue(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /swiftlogin:slogin changepassword Steve x"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive("Admin issued server command: /slogin info Steve"));
    assertFalse(SensitiveCommandMatcher.isSensitive("Admin issued server command: /slogin reload"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /slogin unregister Steve"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /slogin forcelogin Steve"));
  }

  @Test
  void ignoresNonSensitiveAdminAndVanillaCommands() {
    assertFalse(
        SensitiveCommandMatcher.isSensitive("Admin issued server command: /swiftlogin info Steve"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive("Admin issued server command: /swiftlogin reload"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /swiftlogin unregister Steve"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive(
            "Admin issued server command: /swiftlogin forcelogin Steve"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive("Steve issued server command: /gamemode creative"));
    assertFalse(
        SensitiveCommandMatcher.isSensitive("Steve issued server command: /msg Alex hello there"));
  }

  @Test
  void ignoresChatMessagesContainingKeywords() {
    assertFalse(SensitiveCommandMatcher.isSensitive("<Steve> I forgot my login password"));
    assertFalse(SensitiveCommandMatcher.isSensitive("<Alex> please register on the forum"));
  }

  @Test
  void handlesNullEmptyAndMalformedMessages() {
    assertFalse(SensitiveCommandMatcher.isSensitive(null));
    assertFalse(SensitiveCommandMatcher.isSensitive(""));
    assertFalse(SensitiveCommandMatcher.isSensitive("   "));
    assertFalse(SensitiveCommandMatcher.isSensitive("issued server command:"));
    assertFalse(SensitiveCommandMatcher.isSensitive("Steve issued server command: /"));
  }
}
