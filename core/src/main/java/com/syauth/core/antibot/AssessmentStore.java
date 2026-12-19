package com.swiftlogin.core.antibot;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;

/**
 * Thread-safe ring buffer storing the latest anti-bot risk assessments per player name key, bounded
 * at a fixed capacity (default 500 entries), and tracking cumulative decision counters.
 */
public final class AssessmentStore {

  public static final int DEFAULT_CAPACITY = 500;

  private final int capacity;
  private final Map<String, RiskAssessment> entries;
  private final LongAdder totalAllowed = new LongAdder();
  private final LongAdder totalChallenged = new LongAdder();
  private final LongAdder totalDenied = new LongAdder();

  public AssessmentStore() {
    this(DEFAULT_CAPACITY);
  }

  public AssessmentStore(int capacity) {
    this.capacity = capacity > 0 ? capacity : DEFAULT_CAPACITY;
    this.entries =
        new LinkedHashMap<>(capacity, 0.75f, false) {
          @Override
          protected boolean removeEldestEntry(Map.Entry<String, RiskAssessment> eldest) {
            return size() > AssessmentStore.this.capacity;
          }
        };
  }

  /**
   * Records a new risk assessment for a player name key and increments decision counters.
   *
   * @param nameKey normalized username key
   * @param assessment computed assessment
   */
  public synchronized void record(String nameKey, RiskAssessment assessment) {
    if (nameKey == null || assessment == null) {
      return;
    }
    String key = nameKey.toLowerCase(java.util.Locale.ROOT);
    entries.put(key, assessment);
    switch (assessment.decision()) {
      case ALLOW -> totalAllowed.increment();
      case CHALLENGE -> totalChallenged.increment();
      case DENY -> totalDenied.increment();
    }
  }

  /**
   * Retrieves the latest assessment stored for the player name key.
   *
   * @param nameKey normalized username key
   * @return assessment if present, or empty
   */
  public synchronized Optional<RiskAssessment> get(String nameKey) {
    if (nameKey == null) {
      return Optional.empty();
    }
    String key = nameKey.toLowerCase(java.util.Locale.ROOT);
    return Optional.ofNullable(entries.get(key));
  }

  public long totalAllowed() {
    return totalAllowed.sum();
  }

  public long totalChallenged() {
    return totalChallenged.sum();
  }

  public long totalDenied() {
    return totalDenied.sum();
  }

  public synchronized int size() {
    return entries.size();
  }

  public int capacity() {
    return capacity;
  }
}
