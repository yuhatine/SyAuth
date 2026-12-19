package com.swiftlogin.api;

import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;

/**
 * Public developer API for SwiftLogin.
 *
 * <p>Obtain an instance through {@link SwiftLoginProvider#get()} or from Bukkit's {@link
 * org.bukkit.plugin.ServicesManager}.
 */
public interface SwiftLoginApi {

  /**
   * Checks whether the given online player is currently authenticated.
   *
   * @param player player to check
   * @return true if the player is authenticated, false otherwise
   */
  boolean isAuthenticated(Player player);

  /**
   * Checks whether the player with the given username is currently authenticated.
   *
   * @param name player username
   * @return true if the player is authenticated, false otherwise
   */
  boolean isAuthenticated(String name);

  /**
   * Asynchronously checks whether an account exists in storage for the given username.
   *
   * @param name player username
   * @return future completing with true if registered, false otherwise
   */
  CompletableFuture<Boolean> isRegistered(String name);
}
