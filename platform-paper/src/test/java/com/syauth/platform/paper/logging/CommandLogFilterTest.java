package com.swiftlogin.platform.paper.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.api.Test;

class CommandLogFilterTest {

  @Test
  void filtersLogEventCarryingSensitiveCommand() {
    CommandLogFilter filter = new CommandLogFilter();
    LogEvent sensitiveEvent =
        Log4jLogEvent.newBuilder()
            .setMessage(new SimpleMessage("Steve issued server command: /login myPass123"))
            .setLevel(Level.INFO)
            .build();
    LogEvent normalEvent =
        Log4jLogEvent.newBuilder()
            .setMessage(new SimpleMessage("Steve issued server command: /help"))
            .setLevel(Level.INFO)
            .build();

    assertEquals(Filter.Result.DENY, filter.filter(sensitiveEvent));
    assertEquals(Filter.Result.NEUTRAL, filter.filter(normalEvent));
    assertEquals(Filter.Result.NEUTRAL, filter.filter((LogEvent) null));
  }

  @Test
  void filtersOverloadsWithMessagesAndObjects() {
    CommandLogFilter filter = new CommandLogFilter();

    assertEquals(
        Filter.Result.DENY,
        filter.filter(
            null,
            Level.INFO,
            null,
            new SimpleMessage("Alex issued server command: /register Pass123 Pass123"),
            null));
    assertEquals(
        Filter.Result.NEUTRAL,
        filter.filter(
            null, Level.INFO, null, new SimpleMessage("Alex issued server command: /help"), null));

    assertEquals(
        Filter.Result.DENY,
        filter.filter(
            null,
            Level.INFO,
            null,
            (Object) "Steve issued server command: /changepassword old new",
            null));
    assertEquals(
        Filter.Result.NEUTRAL,
        filter.filter(
            null,
            Level.INFO,
            null,
            (Object) "Steve issued server command: /gamemode creative",
            null));

    assertEquals(
        Filter.Result.DENY,
        filter.filter(
            null,
            Level.INFO,
            null,
            "Steve issued server command: /unregister oldPass",
            new Object[] {}));
    assertEquals(
        Filter.Result.NEUTRAL,
        filter.filter(
            null, Level.INFO, null, "Steve issued server command: /msg Alex hi", new Object[] {}));
  }

  @Test
  void installAndUninstallDoesNotThrow() {
    CommandLogFilter filter = CommandLogFilter.install();
    // In test environment, root logger is available in Log4j test classpath
    CommandLogFilter.uninstall(filter);
  }
}
