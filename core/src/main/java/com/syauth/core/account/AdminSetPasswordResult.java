package com.swiftlogin.core.account;

/** Result outcome for an administrator password modification request. */
public sealed interface AdminSetPasswordResult {

  record Success() implements AdminSetPasswordResult {}

  record NotRegistered() implements AdminSetPasswordResult {}

  record PasswordRejected(PasswordIssue issue) implements AdminSetPasswordResult {}

  record Busy() implements AdminSetPasswordResult {}

  record Failure(String reason) implements AdminSetPasswordResult {}
}
