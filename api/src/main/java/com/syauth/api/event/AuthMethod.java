package com.syauth.api.event;

/** Identifies the method by which a player became authenticated. */
public enum AuthMethod {

  /** Player authenticated via the /login command. */
  LOGIN,

  /** Player authenticated via the /register command. */
  REGISTER,

  /** Player was force-authenticated by an administrator. */
  FORCED,

  /** Player was automatically authenticated via an active session. */
  SESSION,

  /** Player's password was changed and their session was renewed. */
  CHANGEPASSWORD,

  /**
   * Player was automatically authenticated because their Floodgate Bedrock identity matched a
   * stored account.
   */
  BEDROCK_AUTO_LOGIN,

  /**
   * Player was automatically registered and authenticated as a Floodgate-verified Bedrock account
   * with internally generated credentials.
   */
  BEDROCK_AUTO_REGISTER;
}
