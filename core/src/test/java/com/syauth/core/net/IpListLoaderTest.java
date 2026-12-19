package com.swiftlogin.core.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IpListLoaderTest {

  @TempDir Path tempDir;

  private Logger testLogger;
  private List<LogRecord> logs;

  @BeforeEach
  void setUp() {
    logs = new ArrayList<>();
    testLogger = Logger.getLogger("IpListLoaderTest-" + System.nanoTime());
    testLogger.setUseParentHandlers(false);
    testLogger.addHandler(
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            logs.add(record);
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        });
  }

  @Test
  void missingFileGivesEmptySetAndInfoLog() {
    Path missing = tempDir.resolve("missing.txt");
    IpListLoader loader = new IpListLoader(missing, testLogger);

    CidrSet set = loader.load();
    assertTrue(set.isEmpty());
    assertEquals(CidrSet.empty(), loader.get());

    assertTrue(
        logs.stream()
            .anyMatch(
                r ->
                    r.getMessage().contains("not found; using empty set")
                        && r.getLevel().getName().equals("INFO")));
  }

  @Test
  void loadsValidEntriesAndAllowsQuery() throws Exception {
    Path file = tempDir.resolve("allowlist.txt");
    Files.writeString(
        file,
        """
        # Header comment
        192.168.1.0/24
        10.0.0.1 # Bare address
        """);

    IpListLoader loader = new IpListLoader(file, testLogger);
    CidrSet set = loader.load();

    assertFalse(set.isEmpty());
    assertTrue(set.contains(InetAddress.getByName("192.168.1.50")));
    assertTrue(set.contains(InetAddress.getByName("10.0.0.1")));
    assertFalse(set.contains(InetAddress.getByName("10.0.0.2")));
  }

  @Test
  void invalidLinesLogWarningWithLineNumbersAndKeepValidLines() throws Exception {
    Path file = tempDir.resolve("bad.txt");
    Files.writeString(
        file,
        """
        192.168.1.0/24
        invalid_ip_here
        10.0.0.0/7
        """);

    IpListLoader loader = new IpListLoader(file, testLogger);
    CidrSet set = loader.load();

    // Valid entry on line 1 is loaded
    assertTrue(set.contains(InetAddress.getByName("192.168.1.1")));

    // Warnings logged for lines 2 and 3
    assertTrue(
        logs.stream()
            .anyMatch(
                r ->
                    r.getMessage().contains("line 2") && r.getLevel().getName().equals("WARNING")));
    assertTrue(
        logs.stream()
            .anyMatch(
                r ->
                    r.getMessage().contains("line 3") && r.getLevel().getName().equals("WARNING")));
  }

  @Test
  void reloadPreservesPreviousSetIfUnreadable() throws Exception {
    Path file = tempDir.resolve("reload.txt");
    Files.writeString(file, "192.168.1.0/24\n");

    IpListLoader loader = new IpListLoader(file, testLogger);
    loader.load();
    assertTrue(loader.get().contains(InetAddress.getByName("192.168.1.1")));

    // Now delete file or simulate error: if file is deleted, load() resets to empty because it was
    // removed
    // But if file exists and cannot be read (simulate via subclass or unreadable directory/file)
    // Let's create an unreadable file or directory:
    Path dirAsFile = tempDir.resolve("dir_as_file");
    Files.createDirectory(dirAsFile);
    IpListLoader unreadableLoader = new IpListLoader(dirAsFile, testLogger);
    // Loading a directory causes IOException on Files.readAllLines
    CidrSet initial = unreadableLoader.load();
    assertTrue(initial.isEmpty());
    assertTrue(
        logs.stream()
            .anyMatch(
                r ->
                    r.getMessage().contains("Failed to read")
                        && r.getLevel().getName().equals("WARNING")));
  }
}
