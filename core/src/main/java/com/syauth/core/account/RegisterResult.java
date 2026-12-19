package com.swiftlogin.core.account;

/** Result outcome for an account registration request. */
public sealed interface RegisterResult {

  record Success(Account account) implements RegisterResult {}

  record InvalidName() implements RegisterResult {}

  record PasswordRejected(PasswordIssue issue) implements RegisterResult {}

  record AlreadyRegistered() implements RegisterResult {}

  record IpLimitReached(int max) implements RegisterResult {}

  record Busy() implements RegisterResult {}

  record Failure(String reason) implements RegisterResult {}
}
