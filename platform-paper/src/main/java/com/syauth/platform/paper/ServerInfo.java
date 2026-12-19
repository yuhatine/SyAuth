package com.swiftlogin.platform.paper;

public record ServerInfo(String bukkitVersion, int javaFeatureVersion, boolean paper) {

  public static ServerInfo detect(String bukkitVersion) {
    int javaFeatureVersion = Runtime.version().feature();
    boolean paper = isPaperEnvironment();
    return new ServerInfo(bukkitVersion != null ? bukkitVersion : "", javaFeatureVersion, paper);
  }

  private static boolean isPaperEnvironment() {
    try {
      Class.forName("io.papermc.paper.event.player.AsyncChatEvent");
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }
}
