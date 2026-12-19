package com.syauth.api;

import java.util.Objects;

/** Static provider accessor for obtaining the {@link SyAuthApi} instance. */
public final class SyAuthProvider {

  private static volatile SyAuthApi instance;

  private SyAuthProvider() {}

  /**
   * Returns the registered {@link SyAuthApi} instance.
   *
   * @return active API instance
   * @throws IllegalStateException if SyAuth is not enabled or fail-closed guard is active
   */
  public static SyAuthApi get() {
    SyAuthApi api = instance;
    if (api == null) {
      throw new IllegalStateException(
          "SyAuth API is not available. Either the plugin is not enabled or fail-closed guard is active.");
    }
    return api;
  }

  /**
   * Registers the active API instance.
   *
   * <p>Internal use only by SyAuth platform bootstrap.
   *
   * @param api active API instance
   */
  public static void register(SyAuthApi api) {
    instance = Objects.requireNonNull(api, "api cannot be null");
  }

  /**
   * Unregisters the API instance upon shutdown or fail-closed activation.
   *
   * <p>Internal use only by SyAuth platform shutdown.
   */
  public static void unregister() {
    instance = null;
  }
}
