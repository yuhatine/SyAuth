package com.swiftlogin.api.event;

/** Identifies the method by which a player became authenticated. */
public enum AuthMethod {

  /** Player authenticated via the /login command. */
  LOGIN,

  /** Player authenticated via the /register command. */
  REGISTER,

  /** Player was force-authenticated by an administrator. */
  FORCED,

  /** Player was automatically authenticated via an active session. */
  SESSION
}
