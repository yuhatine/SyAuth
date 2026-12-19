package com.swiftlogin.core.account;

/** Result outcome for an administrator account deletion request. */
public sealed interface AdminDeleteResult {

  record Success() implements AdminDeleteResult {}

  record NotRegistered() implements AdminDeleteResult {}

  record Busy() implements AdminDeleteResult {}

  record Failure(String reason) implements AdminDeleteResult {}
}
