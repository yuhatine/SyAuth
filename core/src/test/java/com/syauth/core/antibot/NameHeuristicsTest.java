package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class NameHeuristicsTest {

  @Test
  void matchesAnyEvaluatesPatternsAndTruncatesAt32Chars() {
    List<Pattern> patterns =
        List.of(Pattern.compile("^badbot.*", Pattern.CASE_INSENSITIVE), Pattern.compile("hacker"));

    assertTrue(NameHeuristics.matchesAny("badbot_123", patterns));
    assertTrue(NameHeuristics.matchesAny("The_hacker_99", patterns));
    assertFalse(NameHeuristics.matchesAny("normalPlayer", patterns));
    assertFalse(NameHeuristics.matchesAny(null, patterns));
    assertFalse(NameHeuristics.matchesAny("badbot", List.of()));

    // Truncation: 32 chars of 'a' followed by 'hacker' will NOT match 'hacker'
    String longName = "a".repeat(32) + "hacker";
    assertFalse(NameHeuristics.matchesAny(longName, patterns));

    // But if 'hacker' is within the first 32 chars, it matches
    String matchedLongName = "hacker" + "a".repeat(32);
    assertTrue(NameHeuristics.matchesAny(matchedLongName, patterns));
  }

  @Test
  void digitHeavyChecksLengthAndPercentage() {
    // Length < 8 is never digit-heavy
    assertFalse(NameHeuristics.digitHeavy(null));
    assertFalse(NameHeuristics.digitHeavy("1234567")); // length 7

    // Length 8: 4 digits = 50% (< 60%), 5 digits = 62.5% (>= 60%)
    assertFalse(NameHeuristics.digitHeavy("abcd1234")); // 4/8 = 50%
    assertTrue(NameHeuristics.digitHeavy("abc12345")); // 5/8 = 62.5%

    // Length 10: 6 digits = 60%
    assertTrue(NameHeuristics.digitHeavy("user123456")); // 6/10 = 60%
    assertFalse(NameHeuristics.digitHeavy("usern12345")); // 5/10 = 50%

    // All digits
    assertTrue(NameHeuristics.digitHeavy("1234567890"));
  }

  @Test
  void seriesKeyExtractsPrefix() {
    assertEquals(Optional.of("bot"), NameHeuristics.seriesKey("Bot_123"));
    assertEquals(Optional.of("bot"), NameHeuristics.seriesKey("bot456"));
    assertEquals(Optional.of("spam"), NameHeuristics.seriesKey("Spam_01"));
    assertEquals(Optional.of("player"), NameHeuristics.seriesKey("Player_1"));
    assertEquals(Optional.of("player"), NameHeuristics.seriesKey("Player999"));

    // Names not matching pattern
    assertEquals(Optional.empty(), NameHeuristics.seriesKey(null));
    assertEquals(
        Optional.empty(), NameHeuristics.seriesKey("Notch")); // No trailing digits/underscores
    assertEquals(Optional.empty(), NameHeuristics.seriesKey("1234")); // No leading letters
    assertEquals(
        Optional.empty(),
        NameHeuristics.seriesKey("bot")); // Total length < 4 and no digits/underscores
    assertEquals(Optional.empty(), NameHeuristics.seriesKey("b_1")); // Leading letters < 3
    assertEquals(Optional.empty(), NameHeuristics.seriesKey("bot_123_abc")); // Letters after digits
  }
}
