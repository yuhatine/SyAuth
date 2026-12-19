package com.syauth.platform.paper.dialog;

import org.bukkit.entity.Player;

/** Callbacks invoked from native dialog actions. The owning player is always provided. */
public interface DialogCallbacks {

  /**
   * Login dialog submitted.
   *
   * @param player dialog owner
   * @param password raw password text (must be zeroed after use)
   */
  void onLogin(Player player, String password);

  /**
   * Registration dialog submitted.
   *
   * @param player dialog owner
   * @param password raw password text
   * @param confirm raw confirmation text
   */
  void onRegister(Player player, String password, String confirm);

  /**
   * Player asked to switch from the login dialog to the registration dialog.
   *
   * @param player dialog owner
   */
  void onSwitchToRegister(Player player);

  /**
   * Player asked to switch from the registration dialog back to login.
   *
   * @param player dialog owner
   */
  void onSwitchToLogin(Player player);

  /**
   * Status dialog logout button pressed.
   *
   * @param player dialog owner
   */
  void onLogout(Player player);

  /**
   * Dialog closed without an action.
   *
   * @param player dialog owner
   */
  void onCancel(Player player);
}
