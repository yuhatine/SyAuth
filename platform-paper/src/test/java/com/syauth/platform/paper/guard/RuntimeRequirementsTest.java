package com.swiftlogin.platform.paper.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class RuntimeRequirementsTest {

  @Test
  void requiredClassesListContainsAllThreeRequiredClasses() {
    assertTrue(RuntimeRequirements.REQUIRED_CLASSES.contains("org.sqlite.JDBC"));
    assertTrue(
        RuntimeRequirements.REQUIRED_CLASSES.contains("org.apache.logging.log4j.core.Logger"));
    assertTrue(
        RuntimeRequirements.REQUIRED_CLASSES.contains(
            "net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer"));
    assertEquals(3, RuntimeRequirements.REQUIRED_CLASSES.size());
  }

  @Test
  void checkReturnsEmptyAndLogsInfoWhenAllClassesPresent() {
    TestLogHandler handler = new TestLogHandler();
    Logger logger = Logger.getAnonymousLogger();
    logger.setUseParentHandlers(false);
    logger.addHandler(handler);

    List<String> presentClasses = List.of("java.lang.String", "java.util.List");
    List<String> missing =
        RuntimeRequirements.check(getClass().getClassLoader(), presentClasses, logger);

    assertTrue(missing.isEmpty());
    assertTrue(
        handler.records.stream()
            .anyMatch(
                r ->
                    r.getLevel() == Level.INFO
                        && r.getMessage().equals("Runtime requirements OK")));
  }

  @Test
  void checkReturnsMissingClassAndLogsSevereWhenClassMissing() {
    TestLogHandler handler = new TestLogHandler();
    Logger logger = Logger.getAnonymousLogger();
    logger.setUseParentHandlers(false);
    logger.addHandler(handler);

    List<String> testClasses =
        List.of("java.lang.String", "com.swiftlogin.nonexistent.MissingClass");
    List<String> missing =
        RuntimeRequirements.check(getClass().getClassLoader(), testClasses, logger);

    assertEquals(List.of("com.swiftlogin.nonexistent.MissingClass"), missing);
    assertFalse(
        handler.records.stream().anyMatch(r -> r.getMessage().equals("Runtime requirements OK")));
    assertTrue(
        handler.records.stream()
            .anyMatch(
                r ->
                    r.getLevel() == Level.SEVERE
                        && r.getMessage().contains("Missing required runtime class")));
  }

  private static final class TestLogHandler extends Handler {
    private final List<LogRecord> records = new ArrayList<>();

    @Override
    public void publish(LogRecord record) {
      records.add(record);
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
  }
}
