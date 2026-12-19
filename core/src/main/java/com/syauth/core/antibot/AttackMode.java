package com.swiftlogin.core.antibot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages attack mode state and transitions based on short-window connection join rates.
 *
 * <p>Transitions between normal operation and attack mode based on global connection attempts
 * tracked over 10 seconds, and supports administrative manual lockdown.
 */
public final class AttackMode {

  public enum Transition {
    ATTACK_STARTED,
    ATTACK_ENDED,
    LOCKDOWN_ENGAGED,
    LOCKDOWN_DISENGAGED
  }

  @FunctionalInterface
  public interface TransitionListener {
    void onTransition(Transition transition, AttackMode mode, int joinRate);
  }

  private final Clock clock;
  private final List<TransitionListener> listeners = new CopyOnWriteArrayList<>();

  private boolean lockdown;
  private boolean autoActive;
  private Instant since;
  private Instant belowHalfSince;

  public AttackMode(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
  }

  public synchronized void addListener(TransitionListener listener) {
    if (listener != null) {
      listeners.add(listener);
    }
  }

  public synchronized boolean isActive() {
    return lockdown || autoActive;
  }

  public synchronized boolean isLockdown() {
    return lockdown;
  }

  public synchronized Optional<Instant> since() {
    return Optional.ofNullable(since);
  }

  /**
   * Sets manual lockdown mode. A manual lockdown keeps attack mode active until explicitly
   * disengaged, overriding automatic cooldown.
   *
   * @param enabled true to engage lockdown, false to disengage
   */
  public synchronized void setLockdown(boolean enabled) {
    if (this.lockdown == enabled) {
      return;
    }
    boolean wasActive = isActive();
    this.lockdown = enabled;

    if (enabled) {
      if (!wasActive) {
        this.since = clock.instant();
      }
      notifyListeners(Transition.LOCKDOWN_ENGAGED, 0);
    } else {
      notifyListeners(Transition.LOCKDOWN_DISENGAGED, 0);
      if (!autoActive) {
        this.since = null;
        this.belowHalfSince = null;
      }
    }
  }

  /**
   * Checks the join rate tracker against thresholds and updates attack mode status.
   *
   * @param tracker join rate tracker
   * @param triggerThreshold joins per 10s trigger threshold (0 disables auto-trigger)
   * @param cooldownSeconds cooldown seconds after dropping below half threshold
   * @return true if currently active
   */
  public synchronized boolean check(
      JoinRateTracker tracker, int triggerThreshold, int cooldownSeconds) {
    if (tracker == null || triggerThreshold <= 0) {
      return isActive();
    }

    int joinsLast10s = tracker.globalAttempts(Duration.ofSeconds(10));
    boolean wasActive = isActive();

    if (joinsLast10s >= triggerThreshold) {
      belowHalfSince = null;
      if (!autoActive) {
        autoActive = true;
        if (!wasActive) {
          since = clock.instant();
          notifyListeners(Transition.ATTACK_STARTED, joinsLast10s);
        }
      }
    } else if (autoActive) {
      int halfTrigger = triggerThreshold / 2;
      if (joinsLast10s <= halfTrigger) {
        Instant now = clock.instant();
        if (belowHalfSince == null) {
          belowHalfSince = now;
        } else if (Duration.between(belowHalfSince, now).getSeconds() >= cooldownSeconds) {
          autoActive = false;
          belowHalfSince = null;
          if (!lockdown) {
            since = null;
            notifyListeners(Transition.ATTACK_ENDED, joinsLast10s);
          }
        }
      } else {
        // Between halfTrigger and triggerThreshold: count did not stay below half
        belowHalfSince = null;
      }
    }

    return isActive();
  }

  private void notifyListeners(Transition transition, int joinRate) {
    for (TransitionListener listener : listeners) {
      try {
        listener.onTransition(transition, this, joinRate);
      } catch (Throwable ignored) {
      }
    }
  }
}
