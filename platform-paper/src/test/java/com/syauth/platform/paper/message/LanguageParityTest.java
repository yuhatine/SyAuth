package com.swiftlogin.platform.paper.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class LanguageParityTest {

  private Set<String> loadKeys(String resourcePath) throws Exception {
    try (InputStream in = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
      assertNotNull(in, "Resource not found: " + resourcePath);
      YamlConfiguration yaml = new YamlConfiguration();
      yaml.load(new InputStreamReader(in, StandardCharsets.UTF_8));
      Set<String> keys = new TreeSet<>();
      for (String key : yaml.getKeys(true)) {
        if (!yaml.isConfigurationSection(key)) {
          keys.add(key);
        }
      }
      return keys;
    }
  }

  @Test
  void enAndIdLanguageFilesHaveIdenticalKeys() throws Exception {
    Set<String> enKeys = loadKeys("lang/en.yml");
    Set<String> idKeys = loadKeys("lang/id.yml");
    assertEquals(enKeys, idKeys, "Language keys in en.yml and id.yml must match exactly");
  }
}
