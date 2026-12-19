package com.swiftlogin.core.antibot;

import java.util.Objects;
import java.util.Optional;

/** Collected connection, identity, and environmental signals evaluated by {@link RiskEngine}. */
public record RiskInput(
    String nameKey,
    Optional<String> ipKey,
    boolean accountExists,
    Optional<String> lastIpKey,
    int joinAttemptsFromIp,
    boolean onGreylist,
    boolean onBlocklist,
    boolean onIpAllowlist,
    boolean onNameAllowlist,
    boolean suspiciousPatternMatched,
    int nameSeriesCount,
    boolean digitHeavy,
    int recentChallengeFailures,
    boolean attackModeActive,
    boolean brandMissing,
    boolean brandBlocked,
    boolean localeMissing) {

  public RiskInput {
    Objects.requireNonNull(nameKey, "nameKey cannot be null");
    Objects.requireNonNull(ipKey, "ipKey cannot be null");
    Objects.requireNonNull(lastIpKey, "lastIpKey cannot be null");
  }
}
