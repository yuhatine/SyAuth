package com.swiftlogin.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DurationFormatTest {

  @Test
  void formatsSecondsOnly() {
    assertEquals("0s", DurationFormat.shortText(0));
    assertEquals("0s", DurationFormat.shortText(-5));
    assertEquals("45s", DurationFormat.shortText(45));
    assertEquals("59s", DurationFormat.shortText(59));
  }

  @Test
  void formatsMinutesAndSeconds() {
    assertEquals("1m", DurationFormat.shortText(60));
    assertEquals("1m 30s", DurationFormat.shortText(90));
    assertEquals("10m", DurationFormat.shortText(600));
    assertEquals("59m 59s", DurationFormat.shortText(3599));
  }

  @Test
  void formatsHoursAndMinutesAndSeconds() {
    assertEquals("1h", DurationFormat.shortText(3600));
    assertEquals("1h 5m", DurationFormat.shortText(3900));
    assertEquals("1h 30s", DurationFormat.shortText(3630));
    assertEquals("2h 15m 10s", DurationFormat.shortText(8110));
  }
}
