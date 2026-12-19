package com.swiftlogin.platform.paper.api;

import com.swiftlogin.api.SwiftLoginApi;
import com.swiftlogin.core.account.AccountService;
import com.swiftlogin.core.auth.AuthStateRegistry;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;

/** Platform implementation of the public {@link SwiftLoginApi}. */
public final class SwiftLoginApiImpl implements SwiftLoginApi {

  private final AuthStateRegistry authStateRegistry;
  private final AccountService accountService;

  public SwiftLoginApiImpl(AuthStateRegistry authStateRegistry, AccountService accountService) {
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
  }

  @Override
  public boolean isAuthenticated(Player player) {
    if (player == null) {
      return false;
    }
    return authStateRegistry.isAuthenticated(player.getName());
  }

  @Override
  public boolean isAuthenticated(String name) {
    if (name == null || name.isBlank()) {
      return false;
    }
    return authStateRegistry.isAuthenticated(name);
  }

  @Override
  public CompletableFuture<Boolean> isRegistered(String name) {
    return accountService.isRegistered(name);
  }
}
