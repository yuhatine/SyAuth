package com.swiftlogin.api;

import java.util.Objects;

/** Static provider accessor for obtaining the {@link SwiftLoginApi} instance. */
public final class SwiftLoginProvider {

  private static volatile SwiftLoginApi instance;

  private SwiftLoginProvider() {}

  /**
   * Returns the registered {@link SwiftLoginApi} instance.
   *
   * @return active API instance
   * @throws IllegalStateException if SwiftLogin is not enabled or fail-closed guard is active
   */
  public static SwiftLoginApi get() {
    SwiftLoginApi api = instance;
    if (api == null) {
      throw new IllegalStateException(
          "SwiftLogin API is not available. Either the plugin is not enabled or fail-closed guard is active.");
    }
    return api;
  }

  /**
   * Registers the active API instance.
   *
   * <p>Internal use only by SwiftLogin platform bootstrap.
   *
   * @param api active API instance
   */
  public static void register(SwiftLoginApi api) {
    instance = Objects.requireNonNull(api, "api cannot be null");
  }

  /**
   * Unregisters the API instance upon shutdown or fail-closed activation.
   *
   * <p>Internal use only by SwiftLogin platform shutdown.
   */
  public static void unregister() {
    instance = null;
  }
}
