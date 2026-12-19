package com.syauth.platform.paper.dialog;

import com.syauth.platform.paper.config.SyAuthConfig;
import java.util.List;
import org.bukkit.entity.Player;

/**
 * Seams between the dialog orchestration and the native Dialog API. Production uses the
 * reflection-based {@link DialogSupport}; tests use a fake to verify dialog behavior and fallback
 * without a running server.
 */
public interface DialogOpener {

  /** Returns whether native dialogs are available. */
  boolean available();

  /**
   * Opens the login dialog.
   *
   * @param player target player
   * @param config dialog configuration
   * @param callbacks action callbacks
   * @return true when shown
   */
  boolean showLogin(Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks);

  /**
   * Opens the registration dialog.
   *
   * @param player target player
   * @param config dialog configuration
   * @param callbacks action callbacks
   * @return true when shown
   */
  boolean showRegister(Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks);

  /**
   * Opens the authentication status dialog.
   *
   * @param player target player
   * @param title dialog title
   * @param statusLines status text lines
   * @param authenticated whether a logout button is shown
   * @param callbacks action callbacks
   * @return true when shown
   */
  boolean showStatus(
      Player player,
      String title,
      List<String> statusLines,
      boolean authenticated,
      DialogCallbacks callbacks);

  /**
   * Closes an open dialog.
   *
   * @param player target player
   */
  void close(Player player);
}
