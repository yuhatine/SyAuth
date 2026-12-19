package com.swiftlogin.core.antibot;

/**
 * Action determined by anti-bot decision and operational mode.
 *
 * <p>Enforces the hard invariant that no anti-bot action can authenticate a player.
 */
public enum AntiBotAction {
  NONE,
  DENY,
  START_CHALLENGE;

  /**
   * Pure mapping from operational mode, engine decision, and session restoration status to an
   * anti-bot enforcement action.
   *
   * @param mode operational mode ("enforce" or "observe")
   * @param decision risk engine decision
   * @param authenticatedBySession whether the player was restored by a valid session
   * @return enforcement action (NONE, DENY, or START_CHALLENGE)
   */
  public static AntiBotAction decide(
      String mode, Decision decision, boolean authenticatedBySession) {
    if (mode == null || !"enforce".equalsIgnoreCase(mode.trim())) {
      return NONE;
    }
    if (decision == null) {
      return NONE;
    }

    return switch (decision) {
      case DENY -> DENY;
      case CHALLENGE -> authenticatedBySession ? NONE : START_CHALLENGE;
      case ALLOW -> NONE;
    };
  }
}
