package com.swiftlogin.core.audit;

/** Helper utility for preparing audit detail text. */
public final class AuditDetail {

  private static final int MAX_DETAIL_LENGTH = 64;

  private AuditDetail() {}

  /**
   * Sanitizes detail text by stripping ASCII/ISO control characters and truncating to at most 64
   * characters.
   *
   * @param input raw input string
   * @return sanitized string, or null if input was null
   */
  public static String sanitize(String input) {
    if (input == null) {
      return null;
    }
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < input.length(); i++) {
      char c = input.charAt(i);
      if (!Character.isISOControl(c)) {
        sb.append(c);
        if (sb.length() == MAX_DETAIL_LENGTH) {
          break;
        }
      }
    }
    return sb.toString();
  }
}
