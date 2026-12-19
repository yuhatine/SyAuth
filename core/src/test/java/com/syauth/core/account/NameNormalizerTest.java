package com.swiftlogin.core.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class NameNormalizerTest {

  @Test
  void normalizesToLowerCaseWithRootLocale() {
    assertEquals("steve", NameNormalizer.toKey("Steve"));
    assertEquals("steve", NameNormalizer.toKey("STEVE"));
    assertEquals("steve", NameNormalizer.toKey("steve"));
  }

  @Test
  void normalizesCorrectlyUnderTurkishDefaultLocale() {
    Locale defaultLocale = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      assertEquals("istanbul", NameNormalizer.toKey("ISTANBUL"));
    } finally {
      Locale.setDefault(defaultLocale);
    }
  }

  @Test
  void throwsOnNullName() {
    assertThrows(NullPointerException.class, () -> NameNormalizer.toKey(null));
  }
}
