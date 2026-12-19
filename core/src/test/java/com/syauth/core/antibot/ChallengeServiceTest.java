package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.*;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChallengeServiceTest {

  private MutableClock clock;
  private ChallengeService challengeService;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(Instant.parse("2026-03-01T12:00:00Z"));
    challengeService = new ChallengeService(clock, new SecureRandom(), 5, 30, 3);
  }

  @Test
  void generatesCodeWithCorrectLengthAndAlphabet() {
    String code = challengeService.start("steve");
    assertEquals(5, code.length());
    for (char c : code.toCharArray()) {
      assertTrue(ChallengeService.ALPHABET.indexOf(c) >= 0, "Character " + c + " not in alphabet");
    }
  }

  @Test
  void excludedCharactersNeverAppear() {
    Set<Character> excluded = Set.of('I', 'L', 'O', '0', '1', 'i', 'l', 'o');
    for (int i = 0; i < 500; i++) {
      String code = challengeService.start("bot_" + i);
      for (char c : code.toCharArray()) {
        assertFalse(
            excluded.contains(c),
            "Excluded character " + c + " appeared in generated code: " + code);
      }
    }
  }

  @Test
  void successfulSubmissionReturnsPassedAndIsSingleUse() {
    String code = challengeService.start("alex");
    assertTrue(challengeService.isPending("alex"));
    assertEquals(Optional.of(code), challengeService.codeFor("alex"));

    ChallengeService.Result result = challengeService.submit("alex", code);
    assertInstanceOf(ChallengeService.Result.Passed.class, result);

    assertFalse(challengeService.isPending("alex"));
    assertEquals(Optional.empty(), challengeService.codeFor("alex"));

    // Single use: second submission returns NotPending
    ChallengeService.Result secondResult = challengeService.submit("alex", code);
    assertInstanceOf(ChallengeService.Result.NotPending.class, secondResult);
  }

  @Test
  void caseInsensitiveSubmission() {
    String code = challengeService.start("steve");
    ChallengeService.Result result = challengeService.submit("steve", code.toLowerCase());
    assertInstanceOf(ChallengeService.Result.Passed.class, result);
  }

  @Test
  void wrongAttemptsCountdownAndTooMany() {
    String code = challengeService.start("steve");

    ChallengeService.Result r1 = challengeService.submit("steve", "WRONG1");
    assertInstanceOf(ChallengeService.Result.Wrong.class, r1);
    assertEquals(2, ((ChallengeService.Result.Wrong) r1).remainingAttempts());

    ChallengeService.Result r2 = challengeService.submit("steve", "WRONG2");
    assertInstanceOf(ChallengeService.Result.Wrong.class, r2);
    assertEquals(1, ((ChallengeService.Result.Wrong) r2).remainingAttempts());

    ChallengeService.Result r3 = challengeService.submit("steve", "WRONG3");
    assertInstanceOf(ChallengeService.Result.TooMany.class, r3);

    // Exhausted challenge is removed
    assertFalse(challengeService.isPending("steve"));
    ChallengeService.Result r4 = challengeService.submit("steve", code);
    assertInstanceOf(ChallengeService.Result.NotPending.class, r4);
  }

  @Test
  void expiredChallengeReturnsExpired() {
    String code = challengeService.start("steve");
    assertTrue(challengeService.isPending("steve"));

    // Advance clock past 30s TTL
    clock.advance(Duration.ofSeconds(31));

    assertFalse(challengeService.isPending("steve"));
    ChallengeService.Result result = challengeService.submit("steve", code);
    assertInstanceOf(ChallengeService.Result.Expired.class, result);
  }

  @Test
  void submitNotPendingWhenNoChallengeStarted() {
    ChallengeService.Result result = challengeService.submit("nonexistent", "ABCDE");
    assertInstanceOf(ChallengeService.Result.NotPending.class, result);
  }

  @Test
  void replacementOverwritesPreviousChallenge() {
    String code1 = challengeService.start("steve");
    clock.advance(Duration.ofSeconds(10));
    String code2 = challengeService.start("steve");

    assertEquals(Optional.of(code2), challengeService.codeFor("steve"));

    // Old code no longer works
    ChallengeService.Result r1 = challengeService.submit("steve", code1);
    if (!code1.equalsIgnoreCase(code2)) {
      assertInstanceOf(ChallengeService.Result.Wrong.class, r1);
      // New code passes
      ChallengeService.Result r2 = challengeService.submit("steve", code2);
      assertInstanceOf(ChallengeService.Result.Passed.class, r2);
    }
  }

  @Test
  void cancelRemovesChallenge() {
    challengeService.start("steve");
    assertTrue(challengeService.isPending("steve"));

    challengeService.cancel("steve");
    assertFalse(challengeService.isPending("steve"));
  }

  @Test
  void isExpiredChecksAndRemoves() {
    challengeService.start("steve");
    assertFalse(challengeService.isExpired("steve"));

    clock.advance(Duration.ofSeconds(35));
    assertTrue(challengeService.isExpired("steve"));
    // Once removed, isExpired returns false
    assertFalse(challengeService.isExpired("steve"));
  }

  @Test
  void purgeExpiredRemovesOnlyExpired() {
    challengeService.start("player1");
    clock.advance(Duration.ofSeconds(20));
    challengeService.start("player2");

    clock.advance(Duration.ofSeconds(15)); // player1 has 35s (expired), player2 has 15s (active)
    challengeService.purgeExpired();

    assertFalse(challengeService.isPending("player1"));
    assertTrue(challengeService.isPending("player2"));
  }

  private static final class MutableClock extends Clock {
    private Instant current;

    MutableClock(Instant initial) {
      this.current = initial;
    }

    void advance(Duration duration) {
      this.current = this.current.plus(duration);
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current;
    }
  }
}
