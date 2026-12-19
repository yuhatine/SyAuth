package com.syauth.platform.paper.bedrock;

import java.util.Objects;
import java.util.logging.Logger;

/**
 * Selects the Floodgate bridge without ever forcing Floodgate classes to load on servers where the
 * plugin is absent.
 */
public final class FloodgateBridgeFactory {

  static final String FLOODGATE_API_CLASS = "org.geysermc.floodgate.api.FloodgateApi";

  private FloodgateBridgeFactory() {}

  /**
   * Creates the active bridge. Returns an {@link UnavailableFloodgateBridge} and logs one warning
   * when Floodgate is not installed or cannot be initialized.
   *
   * @param logger plugin logger
   * @return usable bridge, never null
   */
  public static FloodgateBridge create(Logger logger) {
    Objects.requireNonNull(logger, "logger cannot be null");
    try {
      Class.forName(FLOODGATE_API_CLASS, false, FloodgateBridgeFactory.class.getClassLoader());
    } catch (ClassNotFoundException | LinkageError e) {
      // Floodgate absent: the plugin logs one clear, config-aware warning at startup.
      return new UnavailableFloodgateBridge();
    }
    try {
      return new FloodgateApiBridge();
    } catch (Throwable t) {
      logger.warning(
          "Floodgate API could not be initialized ("
              + t.getClass().getSimpleName()
              + "). Bedrock auto-authentication is disabled; Java password authentication"
              + " continues to work normally.");
      return new UnavailableFloodgateBridge();
    }
  }
}
