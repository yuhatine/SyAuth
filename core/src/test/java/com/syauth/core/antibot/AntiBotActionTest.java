package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

class AntiBotActionTest {

  @Test
  void observeModeAlwaysReturnsNone() {
    for (Decision d : Decision.values()) {
      assertEquals(AntiBotAction.NONE, AntiBotAction.decide("observe", d, false));
      assertEquals(AntiBotAction.NONE, AntiBotAction.decide("observe", d, true));
      assertEquals(AntiBotAction.NONE, AntiBotAction.decide(null, d, false));
      assertEquals(AntiBotAction.NONE, AntiBotAction.decide("anything_else", d, false));
    }
  }

  @Test
  void enforceModeDenyIsAlwaysDeny() {
    assertEquals(AntiBotAction.DENY, AntiBotAction.decide("enforce", Decision.DENY, false));
    assertEquals(AntiBotAction.DENY, AntiBotAction.decide("enforce", Decision.DENY, true));
    assertEquals(AntiBotAction.DENY, AntiBotAction.decide("ENFORCE", Decision.DENY, false));
  }

  @Test
  void enforceModeAllowIsAlwaysNone() {
    assertEquals(AntiBotAction.NONE, AntiBotAction.decide("enforce", Decision.ALLOW, false));
    assertEquals(AntiBotAction.NONE, AntiBotAction.decide("enforce", Decision.ALLOW, true));
  }

  @Test
  void enforceModeChallengeChecksSessionRestoration() {
    // When NOT restored by session, challenge is required
    assertEquals(
        AntiBotAction.START_CHALLENGE, AntiBotAction.decide("enforce", Decision.CHALLENGE, false));

    // When restored by a valid session, challenge is skipped (NONE)
    assertEquals(AntiBotAction.NONE, AntiBotAction.decide("enforce", Decision.CHALLENGE, true));
  }

  @Test
  void nullDecisionReturnsNone() {
    assertEquals(AntiBotAction.NONE, AntiBotAction.decide("enforce", null, false));
  }

  @Test
  void hardInvariantNoActionCanAuthenticate() {
    // Assert by exhaustive check that all actions in AntiBotAction are safe
    // and none represent or could trigger authentication.
    Set<AntiBotAction> knownActions =
        Set.of(AntiBotAction.NONE, AntiBotAction.DENY, AntiBotAction.START_CHALLENGE);

    for (AntiBotAction action : AntiBotAction.values()) {
      assertTrue(
          knownActions.contains(action),
          "Unexpected action found in AntiBotAction: " + action.name());
      assertFalse(
          action.name().toUpperCase().contains("AUTH"),
          "AntiBotAction must never have an authenticating action: " + action.name());
      assertFalse(
          action.name().toUpperCase().contains("LOGIN"),
          "AntiBotAction must never have a login action: " + action.name());
      assertFalse(
          action.name().toUpperCase().contains("ALLOW_AUTH"),
          "AntiBotAction must never have an allow-auth action: " + action.name());
    }

    assertEquals(
        3,
        AntiBotAction.values().length,
        "AntiBotAction must have exactly 3 values: NONE, DENY, START_CHALLENGE");
  }
}
