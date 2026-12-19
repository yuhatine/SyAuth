package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RiskEngineTest {

  @Test
  void evaluateCleanReturningPlayerReturnsAllowWithZeroOrNegativeScore() {
    // Returning from same IP gives trusted-return (-30)
    RiskInput input =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.of("1.2.3.4"), // same last IP -> trusted-return
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);

    RiskAssessment assessment = RiskEngine.evaluate(input, 30, 90, Collections.emptyMap());
    assertEquals(Decision.ALLOW, assessment.decision());
    assertEquals(-30, assessment.score());
    assertTrue(assessment.signals().stream().anyMatch(s -> "trusted-return".equals(s.code())));
  }

  @Test
  void testAllSignalsAndDefaultPoints() {
    // 1. ip-rate-1: 4 to 7 attempts (+20)
    RiskInput inRate1 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            5,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aRate1 = RiskEngine.evaluate(inRate1, 30, 90, Collections.emptyMap());
    assertEquals(20, aRate1.score());
    assertTrue(
        aRate1.signals().stream().anyMatch(s -> s.code().equals("ip-rate-1") && s.points() == 20));

    // 2. ip-rate-2: 8 to 14 attempts (+40)
    RiskInput inRate2 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            10,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aRate2 = RiskEngine.evaluate(inRate2, 30, 90, Collections.emptyMap());
    assertEquals(40, aRate2.score());
    assertTrue(
        aRate2.signals().stream().anyMatch(s -> s.code().equals("ip-rate-2") && s.points() == 40));
    assertFalse(aRate2.signals().stream().anyMatch(s -> s.code().equals("ip-rate-1")));

    // 3. ip-rate-3: 15+ attempts (+70)
    RiskInput inRate3 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            20,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aRate3 = RiskEngine.evaluate(inRate3, 30, 90, Collections.emptyMap());
    assertEquals(70, aRate3.score());
    assertTrue(
        aRate3.signals().stream().anyMatch(s -> s.code().equals("ip-rate-3") && s.points() == 70));
    assertFalse(aRate3.signals().stream().anyMatch(s -> s.code().equals("ip-rate-2")));
    assertFalse(aRate3.signals().stream().anyMatch(s -> s.code().equals("ip-rate-1")));

    // 4. greylist: +25
    RiskInput inGrey =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            true,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aGrey = RiskEngine.evaluate(inGrey, 30, 90, Collections.emptyMap());
    assertEquals(25, aGrey.score());
    assertTrue(
        aGrey.signals().stream().anyMatch(s -> s.code().equals("greylist") && s.points() == 25));

    // 5. name-pattern: +30
    RiskInput inPattern =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            true,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aPattern = RiskEngine.evaluate(inPattern, 30, 90, Collections.emptyMap());
    assertEquals(30, aPattern.score());
    assertTrue(
        aPattern.signals().stream()
            .anyMatch(s -> s.code().equals("name-pattern") && s.points() == 30));

    // 6. name-series: 3+ names (+35)
    RiskInput inSeries =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            3,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aSeries = RiskEngine.evaluate(inSeries, 30, 90, Collections.emptyMap());
    assertEquals(35, aSeries.score());
    assertTrue(
        aSeries.signals().stream()
            .anyMatch(s -> s.code().equals("name-series") && s.points() == 35));

    // 7. name-digit-heavy: +10
    RiskInput inDigit =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            true,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aDigit = RiskEngine.evaluate(inDigit, 30, 90, Collections.emptyMap());
    assertEquals(10, aDigit.score());
    assertTrue(
        aDigit.signals().stream()
            .anyMatch(s -> s.code().equals("name-digit-heavy") && s.points() == 10));

    // 8. unknown-account: +10
    RiskInput inUnknown =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            false,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment aUnknown = RiskEngine.evaluate(inUnknown, 30, 90, Collections.emptyMap());
    assertEquals(10, aUnknown.score());
    assertTrue(
        aUnknown.signals().stream()
            .anyMatch(s -> s.code().equals("unknown-account") && s.points() == 10));

    // 9. challenge-failures: +40 each, max 2
    RiskInput inFail1 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            1,
            false,
            false,
            false,
            false);
    RiskAssessment aFail1 = RiskEngine.evaluate(inFail1, 30, 90, Collections.emptyMap());
    assertEquals(40, aFail1.score());
    assertTrue(
        aFail1.signals().stream()
            .anyMatch(s -> s.code().equals("challenge-failures") && s.points() == 40));

    RiskInput inFail3 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            3,
            false,
            false,
            false,
            false);
    RiskAssessment aFail3 = RiskEngine.evaluate(inFail3, 30, 90, Collections.emptyMap());
    assertEquals(80, aFail3.score()); // at most 2 counted = 80
    assertTrue(
        aFail3.signals().stream()
            .anyMatch(s -> s.code().equals("challenge-failures") && s.points() == 80));

    // 10. attack-mode: +30 (when not trusted-return)
    RiskInput inAttack =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            true,
            false,
            false,
            false);
    RiskAssessment aAttack = RiskEngine.evaluate(inAttack, 30, 90, Collections.emptyMap());
    assertEquals(30, aAttack.score());
    assertTrue(
        aAttack.signals().stream()
            .anyMatch(s -> s.code().equals("attack-mode") && s.points() == 30));

    // attack-mode skipped when trusted-return
    RiskInput inAttackTrusted =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.of("1.2.3.4"),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            true,
            false,
            false,
            false);
    RiskAssessment aAttackTrusted =
        RiskEngine.evaluate(inAttackTrusted, 30, 90, Collections.emptyMap());
    assertEquals(-30, aAttackTrusted.score());
    assertFalse(aAttackTrusted.signals().stream().anyMatch(s -> s.code().equals("attack-mode")));

    // 11. brand-missing: +25
    RiskInput inBrandMiss =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            true,
            false,
            false);
    RiskAssessment aBrandMiss = RiskEngine.evaluate(inBrandMiss, 30, 90, Collections.emptyMap());
    assertEquals(25, aBrandMiss.score());
    assertTrue(
        aBrandMiss.signals().stream()
            .anyMatch(s -> s.code().equals("brand-missing") && s.points() == 25));

    // 12. brand-blocked: +40
    RiskInput inBrandBlocked =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            true,
            false);
    RiskAssessment aBrandBlocked =
        RiskEngine.evaluate(inBrandBlocked, 30, 90, Collections.emptyMap());
    assertEquals(40, aBrandBlocked.score());
    assertTrue(
        aBrandBlocked.signals().stream()
            .anyMatch(s -> s.code().equals("brand-blocked") && s.points() == 40));

    // 13. locale-missing: +10
    RiskInput inLocale =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            true);
    RiskAssessment aLocale = RiskEngine.evaluate(inLocale, 30, 90, Collections.emptyMap());
    assertEquals(10, aLocale.score());
    assertTrue(
        aLocale.signals().stream()
            .anyMatch(s -> s.code().equals("locale-missing") && s.points() == 10));
  }

  @Test
  void testTierReplacementForJoinRate() {
    // 3 attempts -> 0 points
    RiskInput in3 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            3,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    assertEquals(0, RiskEngine.evaluate(in3, 30, 90, Collections.emptyMap()).score());

    // 7 attempts -> tier 1 only (+20)
    RiskInput in7 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            7,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    assertEquals(20, RiskEngine.evaluate(in7, 30, 90, Collections.emptyMap()).score());

    // 8 attempts -> tier 2 only (+40)
    RiskInput in8 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            8,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    assertEquals(40, RiskEngine.evaluate(in8, 30, 90, Collections.emptyMap()).score());

    // 14 attempts -> tier 2 only (+40)
    RiskInput in14 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            14,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    assertEquals(40, RiskEngine.evaluate(in14, 30, 90, Collections.emptyMap()).score());

    // 15 attempts -> tier 3 only (+70)
    RiskInput in15 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            15,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    assertEquals(70, RiskEngine.evaluate(in15, 30, 90, Collections.emptyMap()).score());
  }

  @Test
  void testBlocklistPrecedenceOverScore() {
    // Score is 0, but on blocklist -> DENY
    RiskInput in =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            true,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment assessment = RiskEngine.evaluate(in, 30, 90, Collections.emptyMap());
    assertEquals(Decision.DENY, assessment.decision());
    assertTrue(assessment.signals().stream().anyMatch(s -> s.code().equals("blocklist")));
  }

  @Test
  void testIpAllowlistWinsOverBlocklistAndScore() {
    // Both IP allowlist and blocklist true, plus high attempt count
    RiskInput in =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            50,
            true,
            true,
            true,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment assessment = RiskEngine.evaluate(in, 30, 90, Collections.emptyMap());
    assertEquals(Decision.ALLOW, assessment.decision());
    assertTrue(assessment.signals().stream().anyMatch(s -> s.code().equals("ip-allowlist")));
  }

  @Test
  void testNameAllowlistRequiresAccount() {
    // Name on allowlist, account exists -> ALLOW even if score >= deny threshold
    RiskInput withAccount =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            50,
            true,
            false,
            false,
            true,
            true,
            5,
            false,
            2,
            false,
            false,
            false,
            false);
    RiskAssessment aWith = RiskEngine.evaluate(withAccount, 30, 90, Collections.emptyMap());
    assertEquals(Decision.ALLOW, aWith.decision());
    assertTrue(aWith.signals().stream().anyMatch(s -> s.code().equals("name-allowlist")));

    // Name on allowlist, but NO account -> name allowlist does not trigger, high score causes DENY
    RiskInput withoutAccount =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            false,
            Optional.empty(),
            50,
            true,
            false,
            false,
            true,
            true,
            5,
            false,
            2,
            false,
            false,
            false,
            false);
    RiskAssessment aWithout = RiskEngine.evaluate(withoutAccount, 30, 90, Collections.emptyMap());
    assertEquals(Decision.DENY, aWithout.decision());
    assertFalse(aWithout.signals().stream().anyMatch(s -> s.code().equals("name-allowlist")));
  }

  @Test
  void testNameAllowlistNeverOverridesBlocklist() {
    // Name on allowlist and account exists, but IP is on blocklist -> blocklist wins (DENY)
    RiskInput in =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            true,
            false,
            true,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment assessment = RiskEngine.evaluate(in, 30, 90, Collections.emptyMap());
    assertEquals(Decision.DENY, assessment.decision());
    assertTrue(assessment.signals().stream().anyMatch(s -> s.code().equals("blocklist")));
  }

  @Test
  void testEmptyIpKeySkipsIpSignals() {
    // Empty IP key (e.g. loopback unusable, exempt, behind proxy without client IP)
    RiskInput in =
        new RiskInput(
            "steve",
            Optional.empty(),
            true,
            Optional.of("1.2.3.4"),
            50,
            true,
            false,
            false,
            false,
            true,
            5,
            false,
            2,
            false,
            false,
            false,
            false);
    RiskAssessment assessment = RiskEngine.evaluate(in, 30, 90, Collections.emptyMap());

    // Only name-pattern (+30) should be evaluated; ip-rate, greylist, series, challenge-failures,
    // trusted-return skipped
    assertEquals(30, assessment.score());
    assertEquals(1, assessment.signals().size());
    assertEquals("name-pattern", assessment.signals().get(0).code());
  }

  @Test
  void testCustomWeightOverrides() {
    Map<String, Integer> weights = Map.of("unknown-account", 50, "name-pattern", 10);
    RiskInput in =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            false,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            true,
            0,
            false,
            0,
            false,
            false,
            false,
            false);
    RiskAssessment assessment = RiskEngine.evaluate(in, 30, 90, weights);
    // unknown-account (50) + name-pattern (10) = 60
    assertEquals(60, assessment.score());
    assertEquals(Decision.CHALLENGE, assessment.decision());
  }

  @Test
  void testThresholdBoundaries() {
    // challengeThreshold = 30, denyThreshold = 90
    // Score 29 -> ALLOW
    RiskInput in29 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            5,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false); // ip-rate-1 = +20
    assertEquals(
        Decision.ALLOW, RiskEngine.evaluate(in29, 30, 90, Collections.emptyMap()).decision());

    // Score 30 -> CHALLENGE
    RiskInput in30 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            true,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            true,
            0,
            false,
            0,
            false,
            false,
            false,
            false); // name-pattern = +30
    assertEquals(
        Decision.CHALLENGE, RiskEngine.evaluate(in30, 30, 90, Collections.emptyMap()).decision());

    // Score 89 -> CHALLENGE
    RiskInput in85 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            false,
            Optional.empty(),
            15,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            false,
            false,
            false,
            false); // unknown-account (10) + ip-rate-3 (70) = 80
    assertEquals(
        Decision.CHALLENGE, RiskEngine.evaluate(in85, 30, 90, Collections.emptyMap()).decision());

    // Score 90 -> DENY
    RiskInput in90 =
        new RiskInput(
            "steve",
            Optional.of("1.2.3.4"),
            false,
            Optional.empty(),
            15,
            false,
            false,
            false,
            false,
            false,
            0,
            true,
            0,
            false,
            false,
            false,
            false); // unknown-account (10) + ip-rate-3 (70) + digit-heavy (10) = 90
    assertEquals(
        Decision.DENY, RiskEngine.evaluate(in90, 30, 90, Collections.emptyMap()).decision());
  }

  @Test
  void testSafeEvaluateHandlesExceptions() {
    // Passing null input causes NullPointerException inside evaluate, safeEvaluate must catch and
    // return CHALLENGE
    RiskAssessment assessment = RiskEngine.safeEvaluate(null, 30, 90, Collections.emptyMap());
    assertEquals(Decision.CHALLENGE, assessment.decision());
    assertEquals(30, assessment.score());
    assertEquals(1, assessment.signals().size());
    assertEquals("engine-error", assessment.signals().get(0).code());
  }

  @Test
  void testAttackModeUnknownAccountAtLeastChallenge() {
    // Unknown account (10 points) alone is below light preset threshold (50)
    // But with attackModeActive=true, unknown account must be at least CHALLENGE
    RiskInput input =
        new RiskInput(
            "unknown_bot",
            Optional.empty(),
            false,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            true, // attack mode active
            false,
            false,
            false);
    RiskAssessment assessment = RiskEngine.evaluate(input, 50, 120, Collections.emptyMap());
    assertEquals(Decision.CHALLENGE, assessment.decision());
  }

  @Test
  void testSafeEvaluateReturnsDenyDuringAttackMode() {
    RiskInput input =
        new RiskInput(
            "player",
            Optional.empty(),
            false,
            Optional.empty(),
            0,
            false,
            false,
            false,
            false,
            false,
            0,
            false,
            0,
            true, // attack mode active
            false,
            false,
            false);
    java.util.Map<String, Integer> throwingWeights =
        new java.util.HashMap<>() {
          @Override
          public boolean containsKey(Object key) {
            throw new RuntimeException("Simulated failure in weights evaluation");
          }
        };
    RiskAssessment assessment = RiskEngine.safeEvaluate(input, 30, 90, throwingWeights);
    assertEquals(Decision.DENY, assessment.decision());
    assertEquals("engine-error", assessment.signals().get(0).code());
  }
}
