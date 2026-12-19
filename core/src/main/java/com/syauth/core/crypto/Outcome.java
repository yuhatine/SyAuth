package com.swiftlogin.core.crypto;

/**
 * Result of an asynchronous hashing or verification operation.
 *
 * @param <T> result value type
 */
public sealed interface Outcome<T> {

  /** Successful completion carrying result value. */
  record Ok<T>(T value) implements Outcome<T> {}

  /** Task rejected because hash executor queue was full. */
  record Busy<T>() implements Outcome<T> {}

  /** Operation failed with an unexpected error. */
  record Error<T>(Throwable cause) implements Outcome<T> {}
}
