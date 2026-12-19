package com.swiftlogin.platform.paper.command;

import java.util.Arrays;

/** Pure validation functions for authentication command arguments and confirmation logic. */
public final class AuthCommandValidators {

  private AuthCommandValidators() {}

  public enum RegisterArgResult {
    VALID,
    MISSING_PASSWORD,
    MISSING_CONFIRMATION,
    PASSWORDS_DONT_MATCH
  }

  /**
   * Validates the arguments provided to /register.
   *
   * @param args command arguments
   * @param requireConfirmation whether confirmation argument is required
   * @return validation result
   */
  public static RegisterArgResult validateRegisterArgs(String[] args, boolean requireConfirmation) {
    if (args == null || args.length == 0 || args[0].isEmpty()) {
      return RegisterArgResult.MISSING_PASSWORD;
    }
    if (requireConfirmation) {
      if (args.length < 2 || args[1].isEmpty()) {
        return RegisterArgResult.MISSING_CONFIRMATION;
      }
      char[] p1 = args[0].toCharArray();
      char[] p2 = args[1].toCharArray();
      try {
        if (!Arrays.equals(p1, p2)) {
          return RegisterArgResult.PASSWORDS_DONT_MATCH;
        }
      } finally {
        Arrays.fill(p1, '\0');
        Arrays.fill(p2, '\0');
      }
    }
    return RegisterArgResult.VALID;
  }

  /**
   * Validates /login arguments.
   *
   * @param args command arguments
   * @return true if valid (at least 1 argument), false otherwise
   */
  public static boolean validateLoginArgs(String[] args) {
    return args != null && args.length >= 1 && !args[0].isEmpty();
  }

  /**
   * Validates /changepassword arguments.
   *
   * @param args command arguments
   * @return true if valid (at least 2 arguments), false otherwise
   */
  public static boolean validateChangePasswordArgs(String[] args) {
    return args != null && args.length >= 2 && !args[0].isEmpty() && !args[1].isEmpty();
  }

  /**
   * Validates /unregister arguments.
   *
   * @param args command arguments
   * @return true if valid (at least 1 argument), false otherwise
   */
  public static boolean validateUnregisterArgs(String[] args) {
    return args != null && args.length >= 1 && !args[0].isEmpty();
  }
}
