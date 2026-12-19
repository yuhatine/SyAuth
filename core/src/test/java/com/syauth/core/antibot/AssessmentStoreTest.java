package com.swiftlogin.core.antibot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AssessmentStoreTest {

  @Test
  void storesAndRetrievesLatestAssessment() {
    AssessmentStore store = new AssessmentStore();
    RiskAssessment assessment = new RiskAssessment(35, Collections.emptyList(), Decision.CHALLENGE);

    store.record("steve", assessment);

    Optional<RiskAssessment> result = store.get("steve");
    assertTrue(result.isPresent());
    assertEquals(35, result.get().score());
    assertEquals(Decision.CHALLENGE, result.get().decision());

    // Case-normalizes key
    Optional<RiskAssessment> uppercaseResult = store.get("STEVE");
    assertTrue(uppercaseResult.isPresent());
    assertEquals(35, uppercaseResult.get().score());
  }

  @Test
  void updatesExistingKeyAndCountsDecisions() {
    AssessmentStore store = new AssessmentStore();

    store.record("steve", new RiskAssessment(10, Collections.emptyList(), Decision.ALLOW));
    store.record("alex", new RiskAssessment(50, Collections.emptyList(), Decision.CHALLENGE));
    store.record("bot", new RiskAssessment(100, Collections.emptyList(), Decision.DENY));
    // Update steve to DENY
    store.record("steve", new RiskAssessment(95, Collections.emptyList(), Decision.DENY));

    assertEquals(1, store.totalAllowed());
    assertEquals(1, store.totalChallenged());
    assertEquals(2, store.totalDenied());

    assertEquals(3, store.size()); // 3 distinct names in store: alex, bot, steve
    assertEquals(95, store.get("steve").get().score());
  }

  @Test
  void enforcesCapacityCapAt500() {
    AssessmentStore store = new AssessmentStore();

    for (int i = 0; i < 600; i++) {
      store.record("player" + i, new RiskAssessment(i, Collections.emptyList(), Decision.ALLOW));
    }

    assertEquals(500, store.size());
    // Early players (0-99) should have been evicted
    assertFalse(store.get("player0").isPresent());
    assertFalse(store.get("player99").isPresent());
    // Later players (100-599) should be present
    assertTrue(store.get("player100").isPresent());
    assertTrue(store.get("player599").isPresent());
  }
}
