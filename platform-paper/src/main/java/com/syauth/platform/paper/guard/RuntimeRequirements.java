package com.swiftlogin.platform.paper.guard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Checks for the presence of required runtime classes on the running server environment. */
public final class RuntimeRequirements {

  public static final List<String> REQUIRED_CLASSES =
      List.of(
          "org.sqlite.JDBC",
          "org.apache.logging.log4j.core.Logger",
          "net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer");

  private RuntimeRequirements() {}

  /**
   * Checks default required runtime classes against the current classloader and logs results.
   *
   * @return list of missing class names, or an empty list if all required classes are present
   */
  public static List<String> check() {
    return check(Logger.getLogger("SwiftLogin"));
  }

  /**
   * Checks default required runtime classes using the provided logger.
   *
   * @param logger the logger to report severe errors and ok status to
   * @return list of missing class names, or an empty list if all required classes are present
   */
  public static List<String> check(Logger logger) {
    return check(RuntimeRequirements.class.getClassLoader(), REQUIRED_CLASSES, logger);
  }

  /**
   * Checks specified required classes against a given classloader and logs results.
   *
   * @param classLoader the classloader to inspect
   * @param requiredClasses the list of fully-qualified class names
   * @param logger the logger to report to
   * @return list of missing class names
   */
  public static List<String> check(
      ClassLoader classLoader, List<String> requiredClasses, Logger logger) {
    List<String> missing = new ArrayList<>();
    for (String className : requiredClasses) {
      try {
        Class.forName(className, false, classLoader);
      } catch (ClassNotFoundException | LinkageError e) {
        missing.add(className);
        if (logger != null) {
          logger.log(Level.SEVERE, "Missing required runtime class: {0}", className);
        }
      }
    }

    if (missing.isEmpty() && logger != null) {
      logger.info("Runtime requirements OK");
    }

    return Collections.unmodifiableList(missing);
  }
}
