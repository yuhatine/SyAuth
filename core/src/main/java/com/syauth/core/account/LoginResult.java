package com.swiftlogin.core.account;

/** Result outcome for an account login authentication request. */
public sealed interface LoginResult {

  record Success(Account account) implements LoginResult {}

  record NotRegistered() implements LoginResult {}

  record WrongPassword() implements LoginResult {}

  record Busy() implements LoginResult {}

  record Failure(String reason) implements LoginResult {}
}
