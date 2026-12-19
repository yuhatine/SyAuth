package com.syauth.platform.paper.bedrock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class FloodgateBridgeFactoryTest {

  @Test
  void missingFloodgateApiYieldsUnavailableBridgeWithoutThrowing() {
    List<String> warnings = new ArrayList<>();
    Logger logger = Logger.getAnonymousLogger();
    logger.setUseParentHandlers(false);
    logger.addHandler(
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            if (record.getLevel().intValue() >= java.util.logging.Level.WARNING.intValue()) {
              warnings.add(record.getMessage());
            }
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        });

    FloodgateBridge bridge = FloodgateBridgeFactory.create(logger);

    assertInstanceOf(UnavailableFloodgateBridge.class, bridge);
    assertFalse(bridge.isAvailable());
    assertFalse(bridge.isFloodgateId(UUID.randomUUID()));
    assertTrue(bridge.identity(UUID.randomUUID(), "Steve").isEmpty());
    assertTrue(
        warnings.isEmpty(),
        "factory itself must not warn when Floodgate is absent; the plugin logs one clear warning");
  }

  @Test
  void unavailableBridgeFailsClosedForNullInputs() {
    UnavailableFloodgateBridge bridge = new UnavailableFloodgateBridge();
    assertFalse(bridge.isFloodgateId(null));
    assertTrue(bridge.identity(null, null).isEmpty());
  }
}
