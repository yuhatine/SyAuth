package com.syauth.platform.paper.command;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure tab-completion helper for administrative commands (/syauth and /slogin).
 *
 * <p>Does not interact with Bukkit APIs or storage backends.
 */
public final class AdminTabCompleter {

  private static final List<String> SUBCOMMANDS =
      List.of(
          "antibot",
          "audit",
          "changepassword",
          "forcelogin",
          "info",
          "migrate",
          "reload",
          "session",
          "unlock",
          "unlock-ip",
          "unregister");

  private AdminTabCompleter() {}

  /**
   * Completes arguments for administrative commands assuming the sender possesses required
   * permissions.
   *
   * @param args command arguments array
   * @param onlineNames collection of online player usernames
   * @param unauthenticatedNames collection of unauthenticated online player usernames
   * @return sorted list of tab completion suggestions
   */
  public static List<String> complete(
      String[] args, Collection<String> onlineNames, Collection<String> unauthenticatedNames) {
    return complete(true, args, onlineNames, unauthenticatedNames);
  }

  /**
   * Completes arguments for administrative commands with permission verification.
   *
   * @param hasPermission whether the sender has administrative permission
   * @param args command arguments array
   * @param onlineNames collection of online player usernames
   * @param unauthenticatedNames collection of unauthenticated online player usernames
   * @return sorted list of tab completion suggestions
   */
  public static List<String> complete(
      boolean hasPermission,
      String[] args,
      Collection<String> onlineNames,
      Collection<String> unauthenticatedNames) {
    if (!hasPermission || args == null || args.length == 0) {
      return Collections.emptyList();
    }

    if (args.length == 1) {
      String prefix = (args[0] == null ? "" : args[0]).toLowerCase(Locale.ROOT);
      return SUBCOMMANDS.stream()
          .filter(sub -> sub.toLowerCase(Locale.ROOT).startsWith(prefix))
          .sorted()
          .toList();
    }

    if (args.length == 2) {
      String sub = (args[0] == null ? "" : args[0]).toLowerCase(Locale.ROOT);
      String namePrefix = (args[1] == null ? "" : args[1]).toLowerCase(Locale.ROOT);

      return switch (sub) {
        case "info", "unregister", "changepassword", "unlock", "audit" ->
            matchNames(onlineNames, namePrefix);
        case "forcelogin" -> matchNames(unauthenticatedNames, namePrefix);
        case "antibot" ->
            List.of("lockdown", "score", "status").stream()
                .filter(s -> s.startsWith(namePrefix))
                .sorted()
                .toList();
        case "session" ->
            java.util.stream.Stream.concat(
                    List.of("revoke", "revokeall").stream(),
                    matchNames(onlineNames, namePrefix).stream())
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(namePrefix))
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
        default -> Collections.emptyList();
      };
    }

    if (args.length == 3) {
      String sub = (args[0] == null ? "" : args[0]).toLowerCase(Locale.ROOT);
      String second = (args[1] == null ? "" : args[1]).toLowerCase(Locale.ROOT);
      String third = (args[2] == null ? "" : args[2]).toLowerCase(Locale.ROOT);
      if ("session".equals(sub) && ("revoke".equals(second) || "revokeall".equals(second))) {
        return matchNames(onlineNames, third);
      }
      if ("antibot".equals(sub)) {
        if ("score".equals(second)) {
          return matchNames(onlineNames, third);
        }
        if ("lockdown".equals(second)) {
          return List.of("off", "on").stream().filter(s -> s.startsWith(third)).sorted().toList();
        }
      }
      return Collections.emptyList();
    }

    return Collections.emptyList();
  }

  private static List<String> matchNames(Collection<String> names, String prefix) {
    if (names == null || names.isEmpty()) {
      return Collections.emptyList();
    }
    return names.stream()
        .filter(Objects::nonNull)
        .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
        .sorted(String.CASE_INSENSITIVE_ORDER)
        .toList();
  }
}
