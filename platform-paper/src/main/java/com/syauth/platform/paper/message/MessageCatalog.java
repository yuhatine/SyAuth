package com.swiftlogin.platform.paper.message;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;

public final class MessageCatalog {

  private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{([A-Za-z0-9_.-]+)\\}");

  private final Map<String, String> primaryMessages;
  private final Map<String, String> fallbackMessages;
  private final Consumer<String> warningLogger;
  private final Set<String> warnedMissingKeys = ConcurrentHashMap.newKeySet();

  public MessageCatalog(
      Map<String, String> primaryMessages,
      Map<String, String> fallbackMessages,
      Consumer<String> warningLogger) {
    this.primaryMessages =
        primaryMessages != null
            ? Collections.unmodifiableMap(new HashMap<>(primaryMessages))
            : Collections.emptyMap();
    this.fallbackMessages =
        fallbackMessages != null
            ? Collections.unmodifiableMap(new HashMap<>(fallbackMessages))
            : Collections.emptyMap();
    this.warningLogger = warningLogger != null ? warningLogger : message -> {};
  }

  public String getRawMessage(String key) {
    Objects.requireNonNull(key, "key cannot be null");
    String message = primaryMessages.get(key);
    if (message != null) {
      return message;
    }
    message = fallbackMessages.get(key);
    if (message != null) {
      return message;
    }
    if (warnedMissingKeys.add(key)) {
      warningLogger.accept("Message key missing from all catalogs: " + key);
    }
    return "<missing: " + key + ">";
  }

  public String getMessage(String key) {
    return getMessage(key, Collections.emptyMap());
  }

  public String getMessage(String key, Map<String, String> placeholders) {
    String raw = getRawMessage(key);
    if (placeholders == null || placeholders.isEmpty()) {
      return raw;
    }
    Matcher matcher = PLACEHOLDER_PATTERN.matcher(raw);
    StringBuilder sb = new StringBuilder();
    while (matcher.find()) {
      String placeholderName = matcher.group(1);
      String replacement = placeholders.get(placeholderName);
      if (replacement != null) {
        matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
      } else {
        matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
      }
    }
    matcher.appendTail(sb);
    return sb.toString();
  }

  public static MessageCatalog load(
      File langFolder,
      String language,
      Function<String, InputStream> resourceSupplier,
      Consumer<String> warningLogger) {
    Map<String, String> fallbackMessages =
        loadYaml(null, "lang/en.yml", resourceSupplier, warningLogger);
    Map<String, String> primaryMessages;
    if ("en".equalsIgnoreCase(language)) {
      primaryMessages = fallbackMessages;
    } else {
      File primaryFile = langFolder != null ? new File(langFolder, language + ".yml") : null;
      primaryMessages =
          loadYaml(primaryFile, "lang/" + language + ".yml", resourceSupplier, warningLogger);
    }
    return new MessageCatalog(primaryMessages, fallbackMessages, warningLogger);
  }

  public static Map<String, String> loadYaml(
      File file,
      String resourcePath,
      Function<String, InputStream> resourceSupplier,
      Consumer<String> warningLogger) {
    Map<String, String> map = new HashMap<>();
    YamlConfiguration yaml = new YamlConfiguration();
    try {
      if (file != null && file.exists()) {
        yaml.load(file);
      } else if (resourceSupplier != null) {
        try (InputStream in = resourceSupplier.apply(resourcePath)) {
          if (in != null) {
            yaml.load(new InputStreamReader(in, StandardCharsets.UTF_8));
          }
        }
      }
      for (String key : yaml.getKeys(true)) {
        if (!yaml.isConfigurationSection(key)) {
          map.put(key, yaml.getString(key, ""));
        }
      }
    } catch (Exception e) {
      if (warningLogger != null) {
        warningLogger.accept(
            "Failed to load messages from "
                + (file != null && file.exists() ? file.getName() : resourcePath)
                + ": "
                + e.getMessage());
      }
    }
    return map;
  }
}
