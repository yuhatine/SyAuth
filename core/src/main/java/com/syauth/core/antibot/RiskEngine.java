package com.swiftlogin.core.antibot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Pure evaluation engine for calculating anti-bot risk scores and connection decisions. */
public final class RiskEngine {

  public static final Map<String, Integer> DEFAULT_POINTS =
      Map.ofEntries(
          Map.entry("ip-rate-1", 20),
          Map.entry("ip-rate-2", 40),
          Map.entry("ip-rate-3", 70),
          Map.entry("greylist", 25),
          Map.entry("name-pattern", 30),
          Map.entry("name-series", 35),
          Map.entry("name-digit-heavy", 10),
          Map.entry("unknown-account", 10),
          Map.entry("trusted-return", -30),
          Map.entry("challenge-failures", 40),
          Map.entry("attack-mode", 30),
          Map.entry("brand-missing", 25),
          Map.entry("brand-blocked", 40),
          Map.entry("locale-missing", 10));

  private RiskEngine() {}

  /**
   * Pure evaluation of risk inputs against thresholds and custom weight overrides.
   *
   * @param input collected risk signals
   * @param challengeThreshold score at which challenge is required
   * @param denyThreshold score at which connection is denied
   * @param weights custom signal weight overrides, or null
   * @return computed risk assessment
   */
  public static RiskAssessment evaluate(
      RiskInput input, int challengeThreshold, int denyThreshold, Map<String, Integer> weights) {
    Objects.requireNonNull(input, "input cannot be null");

    boolean hasIp = input.ipKey().isPresent() && !input.ipKey().get().isBlank();

    // 1. IP allowlist rule: always ALLOW regardless of score, wins over blocklist
    if (hasIp && input.onIpAllowlist()) {
      return new RiskAssessment(0, List.of(new Signal("ip-allowlist", 0)), Decision.ALLOW);
    }

    // 2. IP blocklist rule: always DENY regardless of score
    if (hasIp && input.onBlocklist()) {
      return new RiskAssessment(0, List.of(new Signal("blocklist", 0)), Decision.DENY);
    }

    // 3. Name allowlist rule: ALLOW only if account exists; never overrides blocklist
    if (input.onNameAllowlist() && input.accountExists()) {
      return new RiskAssessment(0, List.of(new Signal("name-allowlist", 0)), Decision.ALLOW);
    }

    List<Signal> signals = new ArrayList<>();

    // IP-based signals are skipped when IP key is empty
    boolean isTrustedReturn = false;
    if (hasIp) {
      // IP rate limiting tiers (mutually exclusive)
      if (input.joinAttemptsFromIp() >= 15) {
        signals.add(new Signal("ip-rate-3", getPoints("ip-rate-3", weights)));
      } else if (input.joinAttemptsFromIp() >= 8) {
        signals.add(new Signal("ip-rate-2", getPoints("ip-rate-2", weights)));
      } else if (input.joinAttemptsFromIp() >= 4) {
        signals.add(new Signal("ip-rate-1", getPoints("ip-rate-1", weights)));
      }

      // Greylist
      if (input.onGreylist()) {
        signals.add(new Signal("greylist", getPoints("greylist", weights)));
      }

      // Name series
      if (input.nameSeriesCount() >= 3) {
        signals.add(new Signal("name-series", getPoints("name-series", weights)));
      }

      // Trusted return (account exists and last IP matches current IP)
      if (input.accountExists()
          && input.lastIpKey().isPresent()
          && input.lastIpKey().get().equals(input.ipKey().get())) {
        isTrustedReturn = true;
        signals.add(new Signal("trusted-return", getPoints("trusted-return", weights)));
      }

      // Challenge failures (capped at 2 counted)
      if (input.recentChallengeFailures() > 0) {
        int count = Math.min(2, input.recentChallengeFailures());
        int unitPoints = getPoints("challenge-failures", weights);
        signals.add(new Signal("challenge-failures", unitPoints * count));
      }
    }

    // Identity and heuristic signals
    if (input.suspiciousPatternMatched()) {
      signals.add(new Signal("name-pattern", getPoints("name-pattern", weights)));
    }

    if (input.digitHeavy()) {
      signals.add(new Signal("name-digit-heavy", getPoints("name-digit-heavy", weights)));
    }

    if (!input.accountExists()) {
      signals.add(new Signal("unknown-account", getPoints("unknown-account", weights)));
    }

    // Attack mode active (unless trusted return)
    if (input.attackModeActive() && !isTrustedReturn) {
      signals.add(new Signal("attack-mode", getPoints("attack-mode", weights)));
    }

    // Client-side brand and locale signals
    if (input.brandMissing()) {
      signals.add(new Signal("brand-missing", getPoints("brand-missing", weights)));
    }

    if (input.brandBlocked()) {
      signals.add(new Signal("brand-blocked", getPoints("brand-blocked", weights)));
    }

    if (input.localeMissing()) {
      signals.add(new Signal("locale-missing", getPoints("locale-missing", weights)));
    }

    int score = 0;
    for (Signal s : signals) {
      score += s.points();
    }

    Decision decision;
    if (score >= denyThreshold) {
      decision = Decision.DENY;
    } else if (score >= challengeThreshold) {
      decision = Decision.CHALLENGE;
    } else {
      decision = Decision.ALLOW;
    }

    if (input.attackModeActive() && !input.accountExists() && decision == Decision.ALLOW) {
      decision = Decision.CHALLENGE;
    }

    return new RiskAssessment(score, Collections.unmodifiableList(signals), decision);
  }

  /**
   * Safely wraps {@link #evaluate}; on any exception returns a fail-to-challenge assessment (or
   * DENY if attack mode is active).
   *
   * @param input risk input
   * @param challengeThreshold challenge threshold
   * @param denyThreshold deny threshold
   * @param weights weights overrides
   * @return assessment
   */
  public static RiskAssessment safeEvaluate(
      RiskInput input, int challengeThreshold, int denyThreshold, Map<String, Integer> weights) {
    try {
      return evaluate(input, challengeThreshold, denyThreshold, weights);
    } catch (Throwable t) {
      boolean attackMode = input != null && input.attackModeActive();
      Decision fallback = attackMode ? Decision.DENY : Decision.CHALLENGE;
      return new RiskAssessment(
          challengeThreshold, List.of(new Signal("engine-error", 0)), fallback);
    }
  }

  private static int getPoints(String code, Map<String, Integer> weights) {
    if (weights != null && weights.containsKey(code)) {
      return weights.get(code);
    }
    return DEFAULT_POINTS.getOrDefault(code, 0);
  }
}
