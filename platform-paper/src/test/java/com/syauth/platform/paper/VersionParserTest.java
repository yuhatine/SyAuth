package com.swiftlogin.platform.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class VersionParserTest {

  @Test
  void parses1182() {
    Optional<ParsedVersion> version = VersionParser.parse("1.18.2-R0.1-SNAPSHOT");
    assertTrue(version.isPresent());
    assertEquals(1, version.get().major());
    assertEquals(18, version.get().minor());
    assertTrue(version.get().patch().isPresent());
    assertEquals(2, version.get().patch().getAsInt());
  }

  @Test
  void parses1214() {
    Optional<ParsedVersion> version = VersionParser.parse("1.21.4-R0.1-SNAPSHOT");
    assertTrue(version.isPresent());
    assertEquals(1, version.get().major());
    assertEquals(21, version.get().minor());
    assertTrue(version.get().patch().isPresent());
    assertEquals(4, version.get().patch().getAsInt());
  }

  @Test
  void parses2612() {
    Optional<ParsedVersion> version = VersionParser.parse("26.1.2-R0.1-SNAPSHOT");
    assertTrue(version.isPresent());
    assertEquals(26, version.get().major());
    assertEquals(1, version.get().minor());
    assertTrue(version.get().patch().isPresent());
    assertEquals(2, version.get().patch().getAsInt());
  }

  @Test
  void returnsEmptyForStringWithNoDigits() {
    Optional<ParsedVersion> version = VersionParser.parse("unknown-server-version");
    assertFalse(version.isPresent());
  }

  @Test
  void returnsEmptyForEmptyString() {
    Optional<ParsedVersion> version = VersionParser.parse("");
    assertFalse(version.isPresent());
  }

  @Test
  void returnsEmptyForNull() {
    Optional<ParsedVersion> version = VersionParser.parse(null);
    assertFalse(version.isPresent());
  }

  @Test
  void parsesVersionWithoutPatch() {
    Optional<ParsedVersion> version = VersionParser.parse("1.18-R0.1-SNAPSHOT");
    assertTrue(version.isPresent());
    assertEquals(1, version.get().major());
    assertEquals(18, version.get().minor());
    assertFalse(version.get().patch().isPresent());
  }
}
