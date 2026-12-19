package com.swiftlogin.core.auth;

/** Represents the authentication lifecycle state of a player connection. */
public enum AuthState {
  /** Player is not yet registered in the database. */
  UNAUTHENTICATED_NEW,

  /** Player is registered in the database but has not yet logged in for this session. */
  UNAUTHENTICATED_REGISTERED,

  /** Player has successfully authenticated for this session. */
  AUTHENTICATED
}
