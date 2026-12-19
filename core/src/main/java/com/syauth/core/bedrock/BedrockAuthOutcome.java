package com.syauth.core.bedrock;

import com.syauth.core.account.Account;

/**
 * Result of a Bedrock auto-authentication attempt against a Floodgate-verified identity.
 *
 * <p>Every outcome is terminal for the joining player; the platform layer maps each variant to a
 * single deterministic action (authenticate, prompt, or disconnect) so that a join can never
 * produce two authentication events.
 */
public sealed interface BedrockAuthOutcome {

  /**
   * An account bound to this Bedrock identity already exists and was authenticated (auto-login
   * enabled).
   */
  record ExistingAuthenticated(Account account) implements BedrockAuthOutcome {}

  /**
   * An account bound to this Bedrock identity exists, but auto-login is disabled; the player must
   * follow the normal password flow.
   */
  record ExistingNotAutoLoggedIn(Account account) implements BedrockAuthOutcome {}

  /** A new Bedrock account was created, hashed, stored, and authenticated. */
  record AutoRegistered(Account account) implements BedrockAuthOutcome {}

  /** No account exists and auto-registration is disabled. */
  record NotRegistered() implements BedrockAuthOutcome {}

  /**
   * The visible username is owned by a different account identity. The Bedrock player must never be
   * authenticated to that account.
   *
   * @param existing the account that currently owns the username
   */
  record NameCollision(Account existing) implements BedrockAuthOutcome {}

  /** Auto-registration was rejected by the per-IP registration limit. */
  record IpLimit(int maxAccountsPerIp) implements BedrockAuthOutcome {}

  /** Another operation on the same username is already in flight. */
  record Busy() implements BedrockAuthOutcome {}

  /**
   * Storage or hashing failed. The platform layer must fail closed (disconnect), never fall back to
   * allowing the player.
   *
   * @param reason non-sensitive diagnostic reason
   */
  record Failure(String reason) implements BedrockAuthOutcome {}
}
