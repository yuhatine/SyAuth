package com.syauth.api;

import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;

/**
 * Public developer API for SyAuth.
 *
 * <p>Obtain an instance through {@link SyAuthProvider#get()} or from Bukkit's {@link
 * org.bukkit.plugin.ServicesManager}.
 */
public interface SyAuthApi {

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

  /**
   * Asynchronously checks whether the account for the given username is bound to a verified
   * Floodgate Bedrock identity.
   *
   * @param name player username
   * @return future completing with true for Bedrock accounts, false otherwise
   */
  CompletableFuture<Boolean> isBedrockAccount(String name);
}
