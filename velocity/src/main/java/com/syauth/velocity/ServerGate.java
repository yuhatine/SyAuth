package com.syauth.velocity;

/**
 * Pure authentication gate decision logic shared with tests.
 *
 * <p>The proxy is the trusted authority for network authentication state, but the backend servers
 * re-verify independently through the shared database, so a gate failure can never grant a player
 * more access than the backends allow.
 */
public final class ServerGate {

  private ServerGate() {}

  /** Gate decision for a connection attempt. */
  public enum Decision {
    /** Allow the connection attempt. */
    ALLOW,
    /** Redirect the connection to the authentication server. */
    REDIRECT_AUTH_SERVER,
    /** Deny and disconnect the player. */
    DENY
  }

  /**
   * Evaluates a connection attempt.
   *
   * @param knownAuthenticated whether the cached state says the player is authenticated
   * @param validationFailed whether session validation itself failed (database problem)
   * @param targetIsAuthServer whether the target is the authentication server
   * @param targetAllowedBeforeAuth whether the target is in the allowed-before-authentication list
   * @param blockUnauthenticatedSwitch whether the gate is enforced for non-auth targets
   * @param disconnectOnProxyAuthFailure whether validation failures must disconnect
   * @param authenticationServerConfigured whether an authentication server is configured
   * @return decision plus a fixed reason code
   */
  public static Decision evaluate(
      boolean knownAuthenticated,
      boolean validationFailed,
      boolean targetIsAuthServer,
      boolean targetAllowedBeforeAuth,
      boolean blockUnauthenticatedSwitch,
      boolean disconnectOnProxyAuthFailure,
      boolean authenticationServerConfigured) {
    if (validationFailed) {
      if (disconnectOnProxyAuthFailure) {
        return Decision.DENY;
      }
      return (blockUnauthenticatedSwitch
              && authenticationServerConfigured
              && !targetIsAuthServer
              && !targetAllowedBeforeAuth)
          ? Decision.REDIRECT_AUTH_SERVER
          : Decision.ALLOW;
    }
    if (knownAuthenticated) {
      return Decision.ALLOW;
    }
    if (targetIsAuthServer || targetAllowedBeforeAuth) {
      return Decision.ALLOW;
    }
    if (!blockUnauthenticatedSwitch) {
      return Decision.ALLOW;
    }
    return authenticationServerConfigured ? Decision.REDIRECT_AUTH_SERVER : Decision.DENY;
  }
}
