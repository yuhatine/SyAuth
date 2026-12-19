package com.swiftlogin.core.auth;

import com.swiftlogin.core.account.NameNormalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Three-scope in-memory brute force throttle with exponential backoff and entry size caps. */
public final class LoginThrottle {

  public static final int MAX_ENTRIES_PER_SCOPE = 100_000;

  public enum Scope {
    NAME_IP,
    IP,
    NAME
  }

  public sealed interface Decision permits Decision.Allowed, Decision.Locked {
    record Allowed() implements Decision {}

    record Locked(long remainingSeconds, Scope scope) implements Decision {}
  }

  public record ScopeRule(int maxFailures, int baseLockSeconds) {
    public ScopeRule {
      if (maxFailures < 1) {
        throw new IllegalArgumentException("maxFailures must be >= 1");
      }
      if (baseLockSeconds < 1) {
        throw new IllegalArgumentException("baseLockSeconds must be >= 1");
      }
    }
  }

  public record Rules(
      boolean enabled,
      int windowSeconds,
      int backoffMultiplier,
      int maxLockSeconds,
      ScopeRule nameIp,
      ScopeRule ip,
      ScopeRule name) {
    public Rules {
      Objects.requireNonNull(nameIp, "nameIp rule cannot be null");
      Objects.requireNonNull(ip, "ip rule cannot be null");
      Objects.requireNonNull(name, "name rule cannot be null");
    }
  }

  private static final class ScopeEntry {
    private final List<Instant> failureTimestamps = new ArrayList<>();
    private int lockCount = 0;
    private Instant lockedUntil = null;
    private Instant lastActivity;

    ScopeEntry(Instant now) {
      this.lastActivity = now;
    }
  }

  private final Clock clock;
  private volatile Rules rules;
  private final Consumer<String> warningLogger;

  private final ConcurrentMap<String, ScopeEntry> nameIpEntries = new ConcurrentHashMap<>();
  private final ConcurrentMap<String, ScopeEntry> ipEntries = new ConcurrentHashMap<>();
  private final ConcurrentMap<String, ScopeEntry> nameEntries = new ConcurrentHashMap<>();

  private final AtomicReference<Instant> lastCapWarning = new AtomicReference<>(Instant.EPOCH);

  public LoginThrottle(Clock clock, Rules rules) {
    this(clock, rules, null);
  }

  public LoginThrottle(Clock clock, Rules rules, Consumer<String> warningLogger) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.rules = Objects.requireNonNull(rules, "rules cannot be null");
    this.warningLogger = warningLogger;
  }

  public void updateRules(Rules newRules) {
    this.rules = Objects.requireNonNull(newRules, "newRules cannot be null");
  }

  /**
   * Evaluates whether authentication attempts are locked under any active scope.
   *
   * @param name player username or normalized name
   * @param ipKey optional usable IP key
   * @return {@link Decision.Locked} with longest remaining time, or {@link Decision.Allowed}
   */
  public Decision check(String name, Optional<String> ipKey) {
    if (!rules.enabled() || name == null) {
      return new Decision.Allowed();
    }

    String nameKey = NameNormalizer.toKey(name);
    Instant now = clock.instant();

    if (ipKey == null || ipKey.isEmpty()) {
      ScopeEntry entry = nameEntries.get(nameKey);
      if (entry != null) {
        long remaining = checkLock(entry, now);
        if (remaining > 0) {
          return new Decision.Locked(remaining, Scope.NAME);
        }
      }
      return new Decision.Allowed();
    }

    String usableIp = ipKey.get();
    String pairKey = nameKey + "\0" + usableIp;

    long maxRemaining = 0;
    Scope lockedScope = null;

    ScopeEntry pairEntry = nameIpEntries.get(pairKey);
    if (pairEntry != null) {
      long remaining = checkLock(pairEntry, now);
      if (remaining > maxRemaining) {
        maxRemaining = remaining;
        lockedScope = Scope.NAME_IP;
      }
    }

    ScopeEntry ipEntry = ipEntries.get(usableIp);
    if (ipEntry != null) {
      long remaining = checkLock(ipEntry, now);
      if (remaining > maxRemaining) {
        maxRemaining = remaining;
        lockedScope = Scope.IP;
      }
    }

    ScopeEntry nameEntry = nameEntries.get(nameKey);
    if (nameEntry != null) {
      long remaining = checkLock(nameEntry, now);
      if (remaining > maxRemaining) {
        maxRemaining = remaining;
        lockedScope = Scope.NAME;
      }
    }

    if (maxRemaining > 0 && lockedScope != null) {
      return new Decision.Locked(maxRemaining, lockedScope);
    }

    return new Decision.Allowed();
  }

  /**
   * Records a failed login attempt across applicable scopes.
   *
   * @param name player username
   * @param ipKey optional usable IP key
   */
  public void recordFailure(String name, Optional<String> ipKey) {
    if (!rules.enabled() || name == null) {
      return;
    }

    String nameKey = NameNormalizer.toKey(name);
    Instant now = clock.instant();

    if (ipKey == null || ipKey.isEmpty()) {
      // Unusable IP: apply NAME_IP threshold to the name alone
      recordInScope(nameEntries, nameKey, rules.nameIp(), now);
      return;
    }

    String usableIp = ipKey.get();
    String pairKey = nameKey + "\0" + usableIp;

    recordInScope(nameIpEntries, pairKey, rules.nameIp(), now);
    recordInScope(ipEntries, usableIp, rules.ip(), now);
    recordInScope(nameEntries, nameKey, rules.name(), now);
  }

  /**
   * Records a successful login, clearing the NAME_IP pair entry.
   *
   * @param name player username
   * @param ipKey optional usable IP key
   */
  public void recordSuccess(String name, Optional<String> ipKey) {
    if (!rules.enabled() || name == null) {
      return;
    }
    String nameKey = NameNormalizer.toKey(name);
    if (ipKey == null || ipKey.isEmpty()) {
      nameEntries.remove(nameKey);
      return;
    }
    String pairKey = nameKey + "\0" + ipKey.get();
    nameIpEntries.remove(pairKey);
  }

  /**
   * Checks whether the given IP address key is currently locked under the IP scope.
   *
   * @param ipKey optional usable IP key
   * @return true if locked, false if allowed or IP unusable
   */
  public boolean isIpLocked(Optional<String> ipKey) {
    if (!rules.enabled() || ipKey == null || ipKey.isEmpty()) {
      return false;
    }
    ScopeEntry entry = ipEntries.get(ipKey.get());
    if (entry == null) {
      return false;
    }
    return checkLock(entry, clock.instant()) > 0;
  }

  /**
   * Unlocks all throttle records for a player name.
   *
   * @param name player username
   */
  public void unlockName(String name) {
    if (name == null) {
      return;
    }
    String nameKey = NameNormalizer.toKey(name);
    nameEntries.remove(nameKey);
    String prefix = nameKey + "\0";
    nameIpEntries.keySet().removeIf(key -> key.startsWith(prefix));
  }

  /**
   * Unlocks all throttle records for an IP address key.
   *
   * @param ipKey IP address key
   */
  public void unlockIp(String ipKey) {
    if (ipKey == null) {
      return;
    }
    ipEntries.remove(ipKey);
    String suffix = "\0" + ipKey;
    nameIpEntries.keySet().removeIf(key -> key.endsWith(suffix));
  }

  /** Purges entries that are not locked and have had no activity for max(window, maxLock). */
  public void purgeExpired() {
    Instant now = clock.instant();
    long maxRetention = Math.max(rules.windowSeconds(), rules.maxLockSeconds());
    Instant cutoff = now.minusSeconds(maxRetention);

    purgeMap(nameIpEntries, now, cutoff);
    purgeMap(ipEntries, now, cutoff);
    purgeMap(nameEntries, now, cutoff);
  }

  private void recordInScope(
      ConcurrentMap<String, ScopeEntry> map, String key, ScopeRule rule, Instant now) {
    ScopeEntry entry = map.get(key);
    if (entry == null) {
      if (map.size() >= MAX_ENTRIES_PER_SCOPE) {
        long maxRetention = Math.max(rules.windowSeconds(), rules.maxLockSeconds());
        purgeMap(map, now, now.minusSeconds(maxRetention));
        if (map.size() >= MAX_ENTRIES_PER_SCOPE) {
          logCapWarning(now);
          return; // fail-open
        }
      }
      entry = map.computeIfAbsent(key, k -> new ScopeEntry(now));
    }

    synchronized (entry) {
      entry.lastActivity = now;
      Instant windowStart = now.minusSeconds(rules.windowSeconds());
      entry.failureTimestamps.removeIf(t -> t.isBefore(windowStart));
      entry.failureTimestamps.add(now);

      if (entry.failureTimestamps.size() >= rule.maxFailures()) {
        long durationSeconds =
            (long) (rule.baseLockSeconds() * Math.pow(rules.backoffMultiplier(), entry.lockCount));
        if (durationSeconds < 0 || durationSeconds > rules.maxLockSeconds()) {
          durationSeconds = rules.maxLockSeconds();
        }
        entry.lockedUntil = now.plusSeconds(durationSeconds);
        entry.lockCount++;
        entry.failureTimestamps.clear();
      }
    }
  }

  private long checkLock(ScopeEntry entry, Instant now) {
    synchronized (entry) {
      if (entry.lockedUntil != null && now.isBefore(entry.lockedUntil)) {
        long remaining = Duration.between(now, entry.lockedUntil).toSeconds();
        return remaining > 0 ? remaining : 1;
      }
      return 0;
    }
  }

  private void purgeMap(
      ConcurrentMap<String, ScopeEntry> map, Instant now, Instant activityCutoff) {
    map.entrySet()
        .removeIf(
            e -> {
              ScopeEntry entry = e.getValue();
              synchronized (entry) {
                boolean isLocked = entry.lockedUntil != null && now.isBefore(entry.lockedUntil);
                return !isLocked && entry.lastActivity.isBefore(activityCutoff);
              }
            });
  }

  private void logCapWarning(Instant now) {
    Instant last = lastCapWarning.get();
    if (now.isAfter(last.plusSeconds(60))) {
      if (lastCapWarning.compareAndSet(last, now) && warningLogger != null) {
        warningLogger.accept(
            "Login throttle in-memory capacity limit reached (100,000 entries). Failing open for unknown entries.");
      }
    }
  }

  public Rules rules() {
    return rules;
  }
}
