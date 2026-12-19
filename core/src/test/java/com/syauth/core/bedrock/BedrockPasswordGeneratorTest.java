package com.syauth.core.bedrock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BedrockPasswordGeneratorTest {

  @Test
  void generatesRequestedLengthFromUnambiguousAlphabet() {
    BedrockPasswordGenerator generator = new BedrockPasswordGenerator();
    char[] password = generator.generate(32);
    assertEquals(32, password.length);
    for (char c : password) {
      assertTrue(
          BedrockPasswordGenerator.ALPHABET.indexOf(c) >= 0, "character outside alphabet: " + c);
      assertFalse("0O1lI".indexOf(c) >= 0, "ambiguous character generated: " + c);
    }
  }

  @Test
  void clampsLengthToSupportedRange() {
    BedrockPasswordGenerator generator = new BedrockPasswordGenerator();
    assertEquals(16, generator.generate(4).length);
    assertEquals(64, generator.generate(200).length);
    assertEquals(16, BedrockPasswordGenerator.effectiveLength(1));
    assertEquals(64, BedrockPasswordGenerator.effectiveLength(1000));
  }

  @Test
  void validatesLengthBounds() {
    assertFalse(BedrockPasswordGenerator.isValidLength(15));
    assertTrue(BedrockPasswordGenerator.isValidLength(16));
    assertTrue(BedrockPasswordGenerator.isValidLength(64));
    assertFalse(BedrockPasswordGenerator.isValidLength(65));
  }

  @Test
  void generatedPasswordsAreUnique() {
    BedrockPasswordGenerator generator = new BedrockPasswordGenerator();
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < 200; i++) {
      String value = new String(generator.generate());
      assertTrue(seen.add(value), "generator repeated a password");
    }
  }

  @Test
  void defaultLengthIs32AndTwoCallsDiffer() {
    BedrockPasswordGenerator generator = new BedrockPasswordGenerator();
    char[] first = generator.generate();
    char[] second = generator.generate();
    assertEquals(32, first.length);
    assertNotEquals(new String(first), new String(second));
  }
}
