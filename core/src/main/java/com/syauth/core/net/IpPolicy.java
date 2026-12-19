package com.swiftlogin.core.net;

import java.net.InetAddress;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure IP policy evaluation handling address canonicalization, /64 IPv6 prefix aggregation,
 * loopback usability, and exemption lists.
 */
public final class IpPolicy {

  private final boolean treatLoopbackAsUnusable;
  private final Set<String> exemptAddresses;

  public IpPolicy(boolean treatLoopbackAsUnusable, Collection<String> exemptAddresses) {
    this.treatLoopbackAsUnusable = treatLoopbackAsUnusable;
    if (exemptAddresses == null || exemptAddresses.isEmpty()) {
      this.exemptAddresses = Collections.emptySet();
    } else {
      Set<String> normalized = new HashSet<>();
      for (String raw : exemptAddresses) {
        if (raw != null && !raw.isBlank()) {
          normalized.add(raw.trim().toLowerCase(Locale.ROOT));
        }
      }
      this.exemptAddresses = Collections.unmodifiableSet(normalized);
    }
  }

  /**
   * Produces the canonical text representation of an IP address for database storage.
   *
   * <ul>
   *   <li>IPv4-mapped IPv6 addresses (::ffff:x.x.x.x) are unwrapped into standard IPv4 dotted
   *       notation.
   *   <li>IPv6 addresses are returned in lowercase with any scope identifiers (%scope) removed.
   * </ul>
   *
   * @param address target address
   * @return canonical string representation for storage
   */
  public static String exact(InetAddress address) {
    Objects.requireNonNull(address, "address cannot be null");
    byte[] bytes = address.getAddress();

    if (bytes.length == 16 && isIpv4Mapped(bytes)) {
      return (bytes[12] & 0xff)
          + "."
          + (bytes[13] & 0xff)
          + "."
          + (bytes[14] & 0xff)
          + "."
          + (bytes[15] & 0xff);
    }

    String host = address.getHostAddress();
    if (host == null) {
      return "";
    }
    int scopeIndex = host.indexOf('%');
    if (scopeIndex != -1) {
      host = host.substring(0, scopeIndex);
    }
    return host.toLowerCase(Locale.ROOT);
  }

  /**
   * Derives the IP key used for security rules and rate limiting.
   *
   * <ul>
   *   <li>IPv4: standard dotted address.
   *   <li>IPv6: the /64 prefix represented as {@code v6:<first four groups>} in hex.
   *   <li>Returns empty if the address is loopback (when configured as unusable), any-local,
   *       multicast, or listed in the exemption list.
   * </ul>
   *
   * @param address target address
   * @return security rule key, or empty if address is unusable
   */
  public Optional<String> key(InetAddress address) {
    if (address == null) {
      return Optional.empty();
    }

    if (address.isAnyLocalAddress() || address.isMulticastAddress()) {
      return Optional.empty();
    }

    if (treatLoopbackAsUnusable && address.isLoopbackAddress()) {
      return Optional.empty();
    }

    String exactText = exact(address);
    if (exemptAddresses.contains(exactText)) {
      return Optional.empty();
    }

    byte[] bytes = address.getAddress();
    if (bytes.length == 4 || isIpv4Mapped(bytes)) {
      return Optional.of(exactText);
    }

    if (bytes.length == 16) {
      int g0 = ((bytes[0] & 0xff) << 8) | (bytes[1] & 0xff);
      int g1 = ((bytes[2] & 0xff) << 8) | (bytes[3] & 0xff);
      int g2 = ((bytes[4] & 0xff) << 8) | (bytes[5] & 0xff);
      int g3 = ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff);
      return Optional.of(String.format(Locale.ROOT, "v6:%x:%x:%x:%x", g0, g1, g2, g3));
    }

    return Optional.of(exactText);
  }

  /**
   * Derives the IP key for a stored literal IP text representation without performing DNS lookups.
   *
   * @param text stored IP text
   * @return security rule key, or empty if text is not a literal IP or is unusable under policy
   */
  public Optional<String> keyFromText(String text) {
    if (text == null || text.isBlank()) {
      return Optional.empty();
    }
    byte[] bytes = CidrSet.parseLiteralBytes(text);
    if (bytes == null) {
      return Optional.empty();
    }
    try {
      InetAddress address = InetAddress.getByAddress(bytes);
      return key(address);
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  private static boolean isIpv4Mapped(byte[] bytes) {
    if (bytes.length != 16) {
      return false;
    }
    for (int i = 0; i < 10; i++) {
      if (bytes[i] != 0) {
        return false;
      }
    }
    return bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff;
  }

  public boolean treatLoopbackAsUnusable() {
    return treatLoopbackAsUnusable;
  }

  public Set<String> exemptAddresses() {
    return exemptAddresses;
  }
}
