package com.swiftlogin.core.auth;

import com.swiftlogin.core.account.NameNormalizer;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe registry maintaining player authentication states keyed by normalized name. */
public final class AuthStateRegistry {

  private final ConcurrentHashMap<String, AuthState> states = new ConcurrentHashMap<>();

  /**
   * Sets the authentication state for a player key.
   *
   * @param key normalized player name key
   * @param state authentication state
   */
  public void set(String key, AuthState state) {
    Objects.requireNonNull(key, "key cannot be null");
    Objects.requireNonNull(state, "state cannot be null");
    states.put(NameNormalizer.toKey(key), state);
  }

  /**
   * Retrieves the authentication state for a player key if present.
   *
   * @param key normalized player name key
   * @return optional containing the auth state, or empty if unregistered
   */
  public Optional<AuthState> get(String key) {
    if (key == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(states.get(NameNormalizer.toKey(key)));
  }

  /**
   * Checks whether the specified key is explicitly authenticated.
   *
   * @param key normalized player name key
   * @return true if the state is {@link AuthState#AUTHENTICATED}, false otherwise
   */
  public boolean isAuthenticated(String key) {
    if (key == null) {
      return false;
    }
    return states.get(NameNormalizer.toKey(key)) == AuthState.AUTHENTICATED;
  }

  /**
   * Removes the authentication state for a player key.
   *
   * @param key normalized player name key
   */
  public void remove(String key) {
    if (key != null) {
      states.remove(NameNormalizer.toKey(key));
    }
  }

  /** Clears all recorded states. */
  public void clear() {
    states.clear();
  }

  /**
   * Returns the count of registered states.
   *
   * @return count of states
   */
  public int size() {
    return states.size();
  }
}
