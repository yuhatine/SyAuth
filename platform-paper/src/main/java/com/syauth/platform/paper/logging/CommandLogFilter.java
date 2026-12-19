package com.swiftlogin.platform.paper.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

/**
 * Log4j2 filter attached to the root logger to suppress log messages containing sensitive
 * authentication command executions.
 */
public final class CommandLogFilter extends AbstractFilter {

  public CommandLogFilter() {
    super(Filter.Result.DENY, Filter.Result.NEUTRAL);
    start();
  }

  /**
   * Attaches a new filter to the root logger if Log4j2 core is present.
   *
   * @return the installed filter instance, or null if root logger is not a Log4j2 core logger
   */
  public static CommandLogFilter install() {
    try {
      org.apache.logging.log4j.Logger root = LogManager.getRootLogger();
      if (root instanceof Logger coreLogger) {
        CommandLogFilter filter = new CommandLogFilter();
        coreLogger.addFilter(filter);
        return filter;
      }
    } catch (Throwable ignored) {
      // Must never throw
    }
    return null;
  }

  /**
   * Removes the specified filter from the root logger.
   *
   * @param filter filter instance to remove
   */
  public static void uninstall(CommandLogFilter filter) {
    if (filter == null) {
      return;
    }
    try {
      org.apache.logging.log4j.Logger root = LogManager.getRootLogger();
      if (root instanceof Logger coreLogger) {
        if (coreLogger.get() != null) {
          coreLogger.get().removeFilter(filter);
        }
        if (coreLogger.getContext() != null
            && coreLogger.getContext().getConfiguration() != null
            && coreLogger.getContext().getConfiguration().getRootLogger() != null) {
          coreLogger.getContext().getConfiguration().getRootLogger().removeFilter(filter);
        }
      }
    } catch (Throwable ignored) {
      // Must never throw
    }
  }

  private Filter.Result evaluate(String text) {
    try {
      if (text == null || text.isEmpty()) {
        return Filter.Result.NEUTRAL;
      }
      return SensitiveCommandMatcher.isSensitive(text) ? Filter.Result.DENY : Filter.Result.NEUTRAL;
    } catch (Throwable t) {
      return Filter.Result.NEUTRAL;
    }
  }

  @Override
  public Filter.Result filter(LogEvent event) {
    if (event == null) {
      return Filter.Result.NEUTRAL;
    }
    try {
      Message message = event.getMessage();
      return evaluate(message != null ? message.getFormattedMessage() : null);
    } catch (Throwable t) {
      return Filter.Result.NEUTRAL;
    }
  }

  @Override
  public Filter.Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
    try {
      return evaluate(msg != null ? msg.getFormattedMessage() : null);
    } catch (Throwable ex) {
      return Filter.Result.NEUTRAL;
    }
  }

  @Override
  public Filter.Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
    try {
      return evaluate(msg != null ? msg.toString() : null);
    } catch (Throwable ex) {
      return Filter.Result.NEUTRAL;
    }
  }

  @Override
  public Filter.Result filter(
      Logger logger, Level level, Marker marker, String msg, Object... params) {
    try {
      if (evaluate(msg) == Filter.Result.DENY) {
        return Filter.Result.DENY;
      }
      if (params != null) {
        for (Object param : params) {
          if (param != null && evaluate(param.toString()) == Filter.Result.DENY) {
            return Filter.Result.DENY;
          }
        }
      }
      return Filter.Result.NEUTRAL;
    } catch (Throwable ex) {
      return Filter.Result.NEUTRAL;
    }
  }

  @Override
  public Filter.Result filter(Logger logger, Level level, Marker marker, String msg, Object p0) {
    return filter(logger, level, marker, msg, new Object[] {p0});
  }

  @Override
  public Filter.Result filter(
      Logger logger, Level level, Marker marker, String msg, Object p0, Object p1) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1});
  }

  @Override
  public Filter.Result filter(
      Logger logger, Level level, Marker marker, String msg, Object p0, Object p1, Object p2) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2, p3});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3,
      Object p4) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2, p3, p4});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3,
      Object p4,
      Object p5) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2, p3, p4, p5});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3,
      Object p4,
      Object p5,
      Object p6) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2, p3, p4, p5, p6});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3,
      Object p4,
      Object p5,
      Object p6,
      Object p7) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2, p3, p4, p5, p6, p7});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3,
      Object p4,
      Object p5,
      Object p6,
      Object p7,
      Object p8) {
    return filter(logger, level, marker, msg, new Object[] {p0, p1, p2, p3, p4, p5, p6, p7, p8});
  }

  @Override
  public Filter.Result filter(
      Logger logger,
      Level level,
      Marker marker,
      String msg,
      Object p0,
      Object p1,
      Object p2,
      Object p3,
      Object p4,
      Object p5,
      Object p6,
      Object p7,
      Object p8,
      Object p9) {
    return filter(
        logger, level, marker, msg, new Object[] {p0, p1, p2, p3, p4, p5, p6, p7, p8, p9});
  }
}
