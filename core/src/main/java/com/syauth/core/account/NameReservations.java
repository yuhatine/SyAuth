package com.swiftlogin.core.account;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe registry mapping normalized player names to the connection UUID reserving them. */
public final class NameReservations {

  private final ConcurrentHashMap<String, UUID> reservations = new ConcurrentHashMap<>();

  /**
   * Attempts to reserve a name key for a specific connection UUID.
   *
   * @param key player name or normalized key
   * @param uuid connection UUID
   * @return true if reservation succeeded, false if already reserved
   */
  public boolean reserve(String key, UUID uuid) {
    Objects.requireNonNull(key, "key cannot be null");
    Objects.requireNonNull(uuid, "uuid cannot be null");
    String normKey = NameNormalizer.toKey(key);
    return reservations.putIfAbsent(normKey, uuid) == null;
  }

  /**
   * Checks whether a name key is currently reserved.
   *
   * @param key player name or normalized key
   * @return true if reserved, false otherwise
   */
  public boolean isReserved(String key) {
    if (key == null) {
      return false;
    }
    return reservations.containsKey(NameNormalizer.toKey(key));
  }

  /**
   * Releases a reservation only if held by the specified connection UUID.
   *
   * @param key player name or normalized key
   * @param uuid connection UUID
   * @return true if released, false if not held by this UUID
   */
  public boolean release(String key, UUID uuid) {
    if (key == null || uuid == null) {
      return false;
    }
    String normKey = NameNormalizer.toKey(key);
    return reservations.remove(normKey, uuid);
  }

  /**
   * Returns the connection UUID holding the reservation for a name key, if any.
   *
   * @param key player name or normalized key
   * @return optional containing the holder UUID
   */
  public Optional<UUID> holder(String key) {
    if (key == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(reservations.get(NameNormalizer.toKey(key)));
  }

  /** Clears all name reservations. */
  public void clear() {
    reservations.clear();
  }

  /**
   * Returns the count of active reservations.
   *
   * @return active reservation count
   */
  public int size() {
    return reservations.size();
  }
}
