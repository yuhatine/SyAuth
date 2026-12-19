package com.swiftlogin.core.account;

/** Result outcome for an account self-unregistration request. */
public sealed interface UnregisterResult {

  record Success() implements UnregisterResult {}

  record NotRegistered() implements UnregisterResult {}

  record WrongPassword() implements UnregisterResult {}

  record Busy() implements UnregisterResult {}

  record Failure(String reason) implements UnregisterResult {}
}
