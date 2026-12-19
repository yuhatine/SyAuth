package com.syauth.platform.paper.logging;

import java.util.Locale;
import java.util.Set;

/**
 * Pure matcher identifying server log messages that record sensitive player authentication
 * commands.
 */
public final class SensitiveCommandMatcher {

  private static final String SERVER_COMMAND_TAG = "issued server command:";

  private static final Set<String> SENSITIVE_COMMANDS =
      Set.of("login", "l", "register", "reg", "changepassword", "changepass", "unregister");

  private SensitiveCommandMatcher() {}

  /**
   * Evaluates whether a formatted log line contains a sensitive command execution.
   *
   * @param message log line text
   * @return true if sensitive command parameters are present, false otherwise
   */
  public static boolean isSensitive(String message) {
    if (message == null || message.isEmpty()) {
      return false;
    }

    String lower = message.toLowerCase(Locale.ROOT);
    int tagIndex = lower.indexOf(SERVER_COMMAND_TAG);
    if (tagIndex == -1) {
      return false;
    }

    String commandSection = message.substring(tagIndex + SERVER_COMMAND_TAG.length()).trim();
    while (commandSection.startsWith("/")) {
      commandSection = commandSection.substring(1).stripLeading();
    }
    if (commandSection.isEmpty()) {
      return false;
    }

    String[] tokens = commandSection.split("\\s+");
    if (tokens.length == 0 || tokens[0].isEmpty()) {
      return false;
    }

    String first = tokens[0].toLowerCase(Locale.ROOT);
    if (first.startsWith("syauth:")) {
      first = first.substring("syauth:".length());
    }

    if (SENSITIVE_COMMANDS.contains(first)) {
      return true;
    }

    if (("syauth".equals(first) || "sya".equals(first) || "slogin".equals(first))
        && tokens.length >= 2) {
      String sub = tokens[1].toLowerCase(Locale.ROOT);
      return "changepassword".equals(sub) || "changepass".equals(sub);
    }

    return false;
  }
}
