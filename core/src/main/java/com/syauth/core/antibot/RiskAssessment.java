package com.swiftlogin.core.antibot;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Result of evaluating connection risk. */
public record RiskAssessment(int score, List<Signal> signals, Decision decision) {

  public RiskAssessment {
    Objects.requireNonNull(signals, "signals cannot be null");
    Objects.requireNonNull(decision, "decision cannot be null");
    signals = Collections.unmodifiableList(signals);
  }
}
