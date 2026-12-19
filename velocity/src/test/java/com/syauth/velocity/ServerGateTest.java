package com.syauth.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.syauth.velocity.ServerGate.Decision;
import org.junit.jupiter.api.Test;

class ServerGateTest {

  private static Decision evaluate(
      boolean authenticated,
      boolean validationFailed,
      boolean targetAuth,
      boolean targetAllowedBefore,
      boolean blockSwitch,
      boolean disconnectOnFailure,
      boolean authConfigured) {
    return ServerGate.evaluate(
        authenticated,
        validationFailed,
        targetAuth,
        targetAllowedBefore,
        blockSwitch,
        disconnectOnFailure,
        authConfigured);
  }

  @Test
  void authenticatedPlayersMayJoinAnyServer() {
    assertEquals(Decision.ALLOW, evaluate(true, false, false, false, true, true, true));
  }

  @Test
  void unauthenticatedPlayersAreRedirectedToAuthServer() {
    assertEquals(
        Decision.REDIRECT_AUTH_SERVER, evaluate(false, false, false, false, true, true, true));
  }

  @Test
  void unauthenticatedPlayersMayJoinAuthAndAllowedServers() {
    assertEquals(Decision.ALLOW, evaluate(false, false, true, false, true, true, true));
    assertEquals(Decision.ALLOW, evaluate(false, false, false, true, true, true, true));
  }

  @Test
  void switchBlockingDisabledAllowsUnauthenticated() {
    assertEquals(Decision.ALLOW, evaluate(false, false, false, false, false, true, true));
  }

  @Test
  void missingAuthServerDeniesUnauthenticatedProtectedAccess() {
    assertEquals(Decision.DENY, evaluate(false, false, false, false, true, true, false));
  }

  @Test
  void validationFailureDisconnectsWhenConfigured() {
    assertEquals(Decision.DENY, evaluate(false, true, false, false, true, true, true));
    // Even the auth server is not a valid destination when identity cannot be validated.
    assertEquals(Decision.DENY, evaluate(false, true, true, false, true, true, true));
  }

  @Test
  void validationFailureFallsBackToRedirectWhenConfiguredNotToDisconnect() {
    assertEquals(
        Decision.REDIRECT_AUTH_SERVER, evaluate(false, true, false, false, true, false, true));
    assertEquals(Decision.ALLOW, evaluate(false, true, true, false, true, false, true));
  }

  @Test
  void validationFailureWithSwitchBlockingDisabledAllows() {
    assertEquals(Decision.ALLOW, evaluate(false, true, false, false, false, false, true));
  }
}
