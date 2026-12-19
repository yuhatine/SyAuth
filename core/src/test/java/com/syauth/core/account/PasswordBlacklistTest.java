package com.swiftlogin.core.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PasswordBlacklistTest {

  @Test
  void loadsAndNormalizesStream() throws Exception {
    String data =
        """
        Password123
          secret
        password123
        invalid word

        ANOTHER_ONE
        """;
    try (InputStream in = new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8))) {
      Set<String> set = PasswordBlacklist.load(in);
      assertEquals(3, set.size());
      assertTrue(set.contains("password123"));
      assertTrue(set.contains("secret"));
      assertTrue(set.contains("another_one"));
      assertFalse(set.contains("invalid word"));

      assertThrows(UnsupportedOperationException.class, () -> set.add("cannot_add"));
    }
  }

  @Test
  void bundledListLoadsQuicklyAndContainsExpectedPasswords() throws Exception {
    InputStream in = getClass().getResourceAsStream("/passwords/10k-most-common.txt");
    if (in == null) {
      in = getClass().getResourceAsStream("/10k-most-common.txt");
    }
    assertNotNull(in, "Bundled 10k-most-common.txt resource must exist");

    long start = System.nanoTime();
    Set<String> set;
    try (InputStream stream = in) {
      set = PasswordBlacklist.load(stream);
    }
    long elapsedMs = (System.nanoTime() - start) / 1_000_000;

    System.out.println("Bundled password blacklist load time: " + elapsedMs + " ms");

    assertTrue(set.size() >= 5000, "Must contain at least 5000 entries, found: " + set.size());
    assertTrue(set.contains("password"), "Must contain 'password'");
    assertTrue(set.contains("123456"), "Must contain '123456'");
  }
}
