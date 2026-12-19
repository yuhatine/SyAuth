package com.swiftlogin.core.util;

/** Pure utility for formatting time durations into concise, human-readable strings. */
public final class DurationFormat {

  private DurationFormat() {}

  /**
   * Formats a duration in seconds into compact human-readable text. Examples: "45s", "1m 30s", "1h
   * 5m".
   *
   * @param seconds total duration in seconds
   * @return formatted duration string
   */
  public static String shortText(long seconds) {
    if (seconds <= 0) {
      return "0s";
    }

    if (seconds < 60) {
      return seconds + "s";
    }

    if (seconds < 3600) {
      long m = seconds / 60;
      long s = seconds % 60;
      return (s == 0) ? m + "m" : m + "m " + s + "s";
    }

    long h = seconds / 3600;
    long rem = seconds % 3600;
    long m = rem / 60;
    long s = rem % 60;

    if (m == 0 && s == 0) {
      return h + "h";
    }
    if (s == 0) {
      return h + "h " + m + "m";
    }
    if (m == 0) {
      return h + "h " + s + "s";
    }
    return h + "h " + m + "m " + s + "s";
  }
}
