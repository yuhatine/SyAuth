package com.swiftlogin.core.account;

/** Result outcome for a password change request. */
public sealed interface ChangeResult {

  record Success() implements ChangeResult {}

  record NotRegistered() implements ChangeResult {}

  record WrongPassword() implements ChangeResult {}

  record PasswordRejected(PasswordIssue issue) implements ChangeResult {}

  record Busy() implements ChangeResult {}

  record Failure(String reason) implements ChangeResult {}
}
