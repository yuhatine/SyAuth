package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RiskPresetsTest {

  @Test
  void resolvesPresetDefaults() {
    RiskPresets.EffectiveThresholds light = RiskPresets.resolve("light", 0, 0, 0);
    assertEquals(50, light.challengeThreshold());
    assertEquals(120, light.denyThreshold());
    assertEquals(40, light.attackModeTrigger());

    RiskPresets.EffectiveThresholds strict = RiskPresets.resolve("strict", 0, 0, 0);
    assertEquals(30, strict.challengeThreshold());
    assertEquals(90, strict.denyThreshold());
    assertEquals(20, strict.attackModeTrigger());

    RiskPresets.EffectiveThresholds paranoid = RiskPresets.resolve("paranoid", 0, 0, 0);
    assertEquals(15, paranoid.challengeThreshold());
    assertEquals(70, paranoid.denyThreshold());
    assertEquals(10, paranoid.attackModeTrigger());

    // Unknown preset falls back to strict
    RiskPresets.EffectiveThresholds fallback = RiskPresets.resolve("custom", 0, 0, 0);
    assertEquals(30, fallback.challengeThreshold());
    assertEquals(90, fallback.denyThreshold());
    assertEquals(20, fallback.attackModeTrigger());
  }

  @Test
  void explicitConfigValuesOverridePresets() {
    RiskPresets.EffectiveThresholds overridden = RiskPresets.resolve("light", 45, 110, 35);
    assertEquals(45, overridden.challengeThreshold());
    assertEquals(110, overridden.denyThreshold());
    assertEquals(35, overridden.attackModeTrigger());

    // Partial override
    RiskPresets.EffectiveThresholds partial = RiskPresets.resolve("strict", 0, 80, 0);
    assertEquals(30, partial.challengeThreshold());
    assertEquals(80, partial.denyThreshold());
    assertEquals(20, partial.attackModeTrigger());
  }
}
