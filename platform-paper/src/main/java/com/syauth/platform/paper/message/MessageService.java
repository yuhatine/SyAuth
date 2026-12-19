package com.swiftlogin.platform.paper.message;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

public final class MessageService {

  private static final LegacyComponentSerializer SERIALIZER =
      LegacyComponentSerializer.builder().character('&').hexColors().build();

  private final MessageCatalog catalog;

  public MessageService(MessageCatalog catalog) {
    this.catalog = Objects.requireNonNull(catalog, "catalog cannot be null");
  }

  public MessageCatalog catalog() {
    return catalog;
  }

  public Component render(String key) {
    return render(key, Collections.emptyMap());
  }

  public Component render(String key, Map<String, String> placeholders) {
    Objects.requireNonNull(key, "key cannot be null");
    String text = catalog.getMessage(key, placeholders);
    if (!"prefix".equals(key)) {
      String prefix = catalog.getMessage("prefix");
      if (!"<missing: prefix>".equals(prefix)) {
        text = prefix + text;
      }
    }
    return SERIALIZER.deserialize(text);
  }

  public Component renderWithoutPrefix(String key, Map<String, String> placeholders) {
    Objects.requireNonNull(key, "key cannot be null");
    return SERIALIZER.deserialize(catalog.getMessage(key, placeholders));
  }

  public void send(Audience audience, String key) {
    send(audience, key, Collections.emptyMap());
  }

  public void send(Audience audience, String key, Map<String, String> placeholders) {
    Objects.requireNonNull(audience, "audience cannot be null");
    audience.sendMessage(render(key, placeholders));
  }
}
