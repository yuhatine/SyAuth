package com.swiftlogin.platform.paper.listener;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Evaluates whether a raw command line is permissible for an unauthenticated player. */
public final class CommandGate {

  private static final Set<String> DEFAULT_ALLOWED =
      Set.of(
          "login",
          "l",
          "register",
          "reg",
          "swiftlogin:login",
          "swiftlogin:l",
          "swiftlogin:register",
          "swiftlogin:reg",
          "captcha",
          "verify",
          "swiftlogin:captcha",
          "swiftlogin:verify");

  private final Set<String> allowedCommands;

  /**
   * Constructs a command gate with optional additional allowed commands.
   *
   * @param extraAllowedCommands additional commands permitted without authentication
   */
  public CommandGate(Collection<String> extraAllowedCommands) {
    Set<String> commands = new HashSet<>(DEFAULT_ALLOWED);
    if (extraAllowedCommands != null) {
      for (String cmd : extraAllowedCommands) {
        if (cmd != null) {
          String normalized = cmd.trim();
          while (normalized.startsWith("/")) {
            normalized = normalized.substring(1).stripLeading();
          }
          if (!normalized.isEmpty()) {
            int spaceIdx = normalized.indexOf(' ');
            String token =
                (spaceIdx == -1 ? normalized : normalized.substring(0, spaceIdx))
                    .toLowerCase(Locale.ROOT);
            commands.add(token);
          }
        }
      }
    }
    this.allowedCommands = Set.copyOf(commands);
  }

  /** Constructs a default command gate with only login and register commands allowed. */
  public CommandGate() {
    this(Set.of());
  }

  /**
   * Checks whether the given command line is permitted.
   *
   * @param rawCommandLine raw input command line (may include leading slashes and arguments)
   * @return true if permitted, false otherwise
   */
  public boolean isAllowed(String rawCommandLine) {
    if (rawCommandLine == null) {
      return false;
    }
    String line = rawCommandLine.trim();
    while (line.startsWith("/")) {
      line = line.substring(1).stripLeading();
    }
    if (line.isEmpty()) {
      return false;
    }
    int spaceIndex = line.indexOf(' ');
    String firstToken =
        (spaceIndex == -1 ? line : line.substring(0, spaceIndex)).toLowerCase(Locale.ROOT);
    return allowedCommands.contains(firstToken);
  }
}
