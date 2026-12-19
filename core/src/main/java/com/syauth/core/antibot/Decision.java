package com.swiftlogin.core.antibot;

/** Outcome decision determined by anti-bot evaluation. */
public enum Decision {
  /** Connection allowed without extra challenges. */
  ALLOW,
  /** Connection requires completing a verification code challenge. */
  CHALLENGE,
  /** Connection is refused immediately. */
  DENY
}
