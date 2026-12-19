package com.swiftlogin.platform.paper.message;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MessageCatalogTest {

  @Test
  void fallsBackToEnglishWhenKeyMissingInPrimaryLanguage() {
    Map<String, String> primary = Map.of("error.unavailable", "Tidak tersedia.");
    Map<String, String> fallback =
        Map.of(
            "prefix", "[SwiftLogin] ",
            "error.unavailable", "Unavailable.",
            "error.internal", "Internal error.");

    MessageCatalog catalog = new MessageCatalog(primary, fallback, msg -> {});

    assertEquals("Tidak tersedia.", catalog.getMessage("error.unavailable"));
    assertEquals("[SwiftLogin] ", catalog.getMessage("prefix"));
    assertEquals("Internal error.", catalog.getMessage("error.internal"));
  }

  @Test
  void returnsMissingMarkerAndLogsWarningOnceWhenKeyMissingEverywhere() {
    List<String> warnings = new ArrayList<>();
    MessageCatalog catalog = new MessageCatalog(Map.of(), Map.of(), warnings::add);

    String message1 = catalog.getMessage("nonexistent.key");
    String message2 = catalog.getMessage("nonexistent.key");

    assertEquals("<missing: nonexistent.key>", message1);
    assertEquals("<missing: nonexistent.key>", message2);
    assertEquals(1, warnings.size());
  }

  @Test
  void replacesPlaceholdersAndLeavesUnknownIntact() {
    Map<String, String> messages =
        Map.of(
            "welcome", "Hello {player}, your id is {id}. Unknown is {unknown}.",
            "no_placeholders", "Simple text.");

    MessageCatalog catalog = new MessageCatalog(messages, Map.of(), msg -> {});

    String result = catalog.getMessage("welcome", Map.of("player", "Alice", "id", "42"));
    assertEquals("Hello Alice, your id is 42. Unknown is {unknown}.", result);

    assertEquals("Simple text.", catalog.getMessage("no_placeholders"));
  }
}
