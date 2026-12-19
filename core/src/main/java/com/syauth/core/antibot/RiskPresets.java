package com.swiftlogin.core.antibot;

import java.util.Locale;

/** Resolves risk thresholds and attack mode trigger values according to predefined presets. */
public final class RiskPresets {

  private RiskPresets() {}

  /** Effective threshold settings derived from a preset name and optional explicit overrides. */
  public record EffectiveThresholds(
      int challengeThreshold, int denyThreshold, int attackModeTrigger) {}

  /**
   * Resolves effective thresholds from a preset and explicit config values. If an explicit
   * threshold is 0, the preset value is used.
   *
   * @param presetName preset name ("light", "strict", "paranoid")
   * @param configChallenge custom challenge threshold, or 0
   * @param configDeny custom deny threshold, or 0
   * @param configTrigger custom attack mode trigger, or 0
   * @return effective thresholds
   */
  public static EffectiveThresholds resolve(
      String presetName, int configChallenge, int configDeny, int configTrigger) {
    int defaultChallenge;
    int defaultDeny;
    int defaultTrigger;

    String p = presetName != null ? presetName.trim().toLowerCase(Locale.ROOT) : "strict";
    switch (p) {
      case "light" -> {
        defaultChallenge = 50;
        defaultDeny = 120;
        defaultTrigger = 40;
      }
      case "paranoid" -> {
        defaultChallenge = 15;
        defaultDeny = 70;
        defaultTrigger = 10;
      }
      default -> { // strict
        defaultChallenge = 30;
        defaultDeny = 90;
        defaultTrigger = 20;
      }
    }

    int challenge = configChallenge > 0 ? configChallenge : defaultChallenge;
    int deny = configDeny > 0 ? configDeny : defaultDeny;
    int trigger = configTrigger > 0 ? configTrigger : defaultTrigger;

    return new EffectiveThresholds(challenge, deny, trigger);
  }
}
