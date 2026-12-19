package com.swiftlogin.core.net;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Loads and atomically hot-reloads text-based IP CIDR list files into immutable {@link CidrSet}s.
 *
 * <p>Missing files yield an empty set with an INFO log. Unreadable files or lines with errors log a
 * WARN naming the file and line numbers. On reload failure, the previous set is preserved.
 */
public final class IpListLoader {

  private final Path filePath;
  private final Logger logger;
  private final AtomicReference<CidrSet> currentSet = new AtomicReference<>(CidrSet.empty());
  private volatile Instant lastLoaded = Instant.EPOCH;

  public IpListLoader(Path filePath, Logger logger) {
    this.filePath = Objects.requireNonNull(filePath, "filePath cannot be null");
    this.logger = logger != null ? logger : Logger.getLogger(IpListLoader.class.getName());
  }

  /**
   * Returns the current atomically swapped CidrSet.
   *
   * @return current set (never null)
   */
  public CidrSet get() {
    return currentSet.get();
  }

  /**
   * Loads the IP list from disk, parses valid CIDR entries, and atomically updates the set.
   *
   * @return the newly loaded CidrSet, or previous set if reading failed
   */
  public CidrSet load() {
    String fileName =
        filePath.getFileName() != null ? filePath.getFileName().toString() : filePath.toString();

    if (!Files.exists(filePath)) {
      logger.info("Anti-bot IP list file '" + fileName + "' not found; using empty set.");
      currentSet.set(CidrSet.empty());
      lastLoaded = Instant.now();
      return CidrSet.empty();
    }

    List<String> lines;
    try {
      lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
    } catch (IOException | SecurityException e) {
      logger.warning(
          "Failed to read anti-bot IP list file '"
              + fileName
              + "': "
              + e.getMessage()
              + "; keeping previous set.");
      return currentSet.get();
    }

    CidrSet.ParseResult result = CidrSet.parse(lines);
    if (!result.errors().isEmpty()) {
      for (CidrSet.ParseError error : result.errors()) {
        logger.warning(
            "Anti-bot IP list file '"
                + fileName
                + "' line "
                + error.lineNumber()
                + " error: "
                + error.message()
                + " (entry: '"
                + error.line()
                + "')");
      }
    }

    currentSet.set(result.set());
    lastLoaded = Instant.now();
    return result.set();
  }

  /**
   * Reloads the list from disk, preserving the previous set on I/O error.
   *
   * @return true if file was read and set updated, false if reading failed
   */
  public boolean reload() {
    return reloadWithErrors().isEmpty();
  }

  /**
   * Reloads the list from disk, preserving the previous set on I/O error, and returns any errors.
   *
   * @return list of error messages (empty if successful without warnings)
   */
  public List<String> reloadWithErrors() {
    String fileName =
        filePath.getFileName() != null ? filePath.getFileName().toString() : filePath.toString();
    List<String> errors = new java.util.ArrayList<>();

    if (!Files.exists(filePath)) {
      logger.info("Anti-bot IP list file '" + fileName + "' not found; using empty set.");
      currentSet.set(CidrSet.empty());
      lastLoaded = Instant.now();
      return errors;
    }

    List<String> lines;
    try {
      lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
    } catch (IOException | SecurityException e) {
      String msg = "Failed to read anti-bot IP list file '" + fileName + "': " + e.getMessage();
      logger.warning(msg + "; keeping previous set.");
      errors.add(msg);
      return errors;
    }

    CidrSet.ParseResult result = CidrSet.parse(lines);
    if (!result.errors().isEmpty()) {
      for (CidrSet.ParseError error : result.errors()) {
        String msg =
            fileName
                + " line "
                + error.lineNumber()
                + ": "
                + error.message()
                + " ('"
                + error.line()
                + "')";
        logger.warning(msg);
        errors.add(msg);
      }
    }

    currentSet.set(result.set());
    lastLoaded = Instant.now();
    return errors;
  }

  public Path filePath() {
    return filePath;
  }

  public Instant lastLoaded() {
    return lastLoaded;
  }
}
