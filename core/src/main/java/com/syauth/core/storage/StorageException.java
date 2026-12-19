package com.swiftlogin.core.storage;

/** Unchecked exception thrown when a database or storage operation fails. */
public class StorageException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public StorageException(String message) {
    super(message);
  }

  public StorageException(String message, Throwable cause) {
    super(message, cause);
  }
}
