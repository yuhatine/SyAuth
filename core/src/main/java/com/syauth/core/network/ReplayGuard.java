package com.syauth.core.network;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Bounded single-use nonce cache preventing replay of signed network messages.
 *
 * <p>Nonces are remembered for twice the allowed clock skew window; entries older than that can no
 * longer pass the timestamp check in {@link NetworkMessageCodec}, so forgetting them is safe.
 */
public final class ReplayGuard {

  private static final int MAX_ENTRIES = 10_000;

  private final long retentionMillis;
  private final Map<Long, Long> seen = new HashMap<>();

  /** Creates a guard with the default retention window. */
  public ReplayGuard() {
    this(NetworkMessageCodec.MAX_CLOCK_SKEW_MILLIS * 2);
  }

  /**
   * Creates a guard with a custom retention window.
   *
   * @param retentionMillis how long a nonce stays blocked
   */
  public ReplayGuard(long retentionMillis) {
    this.retentionMillis = retentionMillis;
  }

  /**
   * Records a nonce if it has not been seen recently.
   *
   * @param nonce message nonce
   * @param nowMillis current epoch milliseconds
   * @return true when the nonce is fresh and accepted; false when it is a replay
   */
  public synchronized boolean accept(long nonce, long nowMillis) {
    prune(nowMillis);
    if (seen.containsKey(nonce)) {
      return false;
    }
    if (seen.size() >= MAX_ENTRIES) {
      // Fail safe under pressure: drop the oldest entry rather than unbounded growth.
      Iterator<Map.Entry<Long, Long>> it = seen.entrySet().iterator();
      if (it.hasNext()) {
        it.next();
        it.remove();
      }
    }
    seen.put(nonce, nowMillis);
    return true;
  }

  private void prune(long nowMillis) {
    long cutoff = nowMillis - retentionMillis;
    seen.entrySet().removeIf(entry -> entry.getValue() < cutoff);
  }

  /** Returns the number of remembered nonces (for tests/diagnostics). */
  public synchronized int size() {
    return seen.size();
  }
}
