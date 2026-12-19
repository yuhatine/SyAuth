package com.swiftlogin.core.net;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, thread-safe set of IPv4 and IPv6 CIDR ranges and bare IP addresses.
 *
 * <p>Supports efficient O(log n) lookup over sorted and merged intervals. IPv4-mapped IPv6
 * addresses are automatically unwrapped to IPv4 prior to evaluation.
 */
public final class CidrSet {

  public static final int MAX_ENTRIES = 500_000;
  public static final int MIN_IPV4_PREFIX = 8;
  public static final int MIN_IPV6_PREFIX = 16;

  private static final CidrSet EMPTY =
      new CidrSet(Collections.emptyList(), Collections.emptyList());

  private final List<Ipv4Range> ipv4Ranges;
  private final List<Ipv6Range> ipv6Ranges;

  private CidrSet(List<Ipv4Range> ipv4Ranges, List<Ipv6Range> ipv6Ranges) {
    this.ipv4Ranges = Collections.unmodifiableList(ipv4Ranges);
    this.ipv6Ranges = Collections.unmodifiableList(ipv6Ranges);
  }

  public static CidrSet empty() {
    return EMPTY;
  }

  public boolean isEmpty() {
    return ipv4Ranges.isEmpty() && ipv6Ranges.isEmpty();
  }

  public int ipv4RangeCount() {
    return ipv4Ranges.size();
  }

  public int ipv6RangeCount() {
    return ipv6Ranges.size();
  }

  public int size() {
    return ipv4Ranges.size() + ipv6Ranges.size();
  }

  /**
   * Evaluates whether the given address is matched by any range in this set.
   *
   * @param address target address
   * @return true if the address is contained in this set
   */
  public boolean contains(InetAddress address) {
    if (address == null || isEmpty()) {
      return false;
    }

    byte[] bytes = address.getAddress();
    if (bytes.length == 16 && isIpv4Mapped(bytes)) {
      long ipv4 =
          (((long) (bytes[12] & 0xff)) << 24)
              | (((long) (bytes[13] & 0xff)) << 16)
              | (((long) (bytes[14] & 0xff)) << 8)
              | ((long) (bytes[15] & 0xff));
      return containsIpv4(ipv4);
    }

    if (address instanceof Inet4Address || bytes.length == 4) {
      long ipv4 =
          (((long) (bytes[0] & 0xff)) << 24)
              | (((long) (bytes[1] & 0xff)) << 16)
              | (((long) (bytes[2] & 0xff)) << 8)
              | ((long) (bytes[3] & 0xff));
      return containsIpv4(ipv4);
    }

    if (address instanceof Inet6Address || bytes.length == 16) {
      BigInteger ipv6 = new BigInteger(1, bytes);
      return containsIpv6(ipv6);
    }

    return false;
  }

  private boolean containsIpv4(long target) {
    int low = 0;
    int high = ipv4Ranges.size() - 1;
    while (low <= high) {
      int mid = (low + high) >>> 1;
      Ipv4Range range = ipv4Ranges.get(mid);
      if (target < range.start()) {
        high = mid - 1;
      } else if (target > range.end()) {
        low = mid + 1;
      } else {
        return true;
      }
    }
    return false;
  }

  private boolean containsIpv6(BigInteger target) {
    int low = 0;
    int high = ipv6Ranges.size() - 1;
    while (low <= high) {
      int mid = (low + high) >>> 1;
      Ipv6Range range = ipv6Ranges.get(mid);
      if (target.compareTo(range.start()) < 0) {
        high = mid - 1;
      } else if (target.compareTo(range.end()) > 0) {
        low = mid + 1;
      } else {
        return true;
      }
    }
    return false;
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

  /**
   * Parses CIDR definitions from an input stream.
   *
   * @param in input stream (UTF-8)
   * @return parse result containing the immutable set and any syntax/range errors
   * @throws IOException on I/O error
   */
  public static ParseResult parse(InputStream in) throws IOException {
    Objects.requireNonNull(in, "in cannot be null");
    return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
  }

  /**
   * Parses CIDR definitions from a Reader.
   *
   * @param reader character reader
   * @return parse result containing the immutable set and any syntax/range errors
   * @throws IOException on I/O error
   */
  public static ParseResult parse(Reader reader) throws IOException {
    Objects.requireNonNull(reader, "reader cannot be null");
    BufferedReader br = (reader instanceof BufferedReader b) ? b : new BufferedReader(reader);
    List<String> lines = new ArrayList<>();
    String line;
    while ((line = br.readLine()) != null) {
      lines.add(line);
    }
    return parse(lines);
  }

  /**
   * Parses a list of line strings into a CidrSet.
   *
   * @param lines list of lines
   * @return parse result
   */
  public static ParseResult parse(List<String> lines) {
    Objects.requireNonNull(lines, "lines cannot be null");
    List<ParseError> errors = new ArrayList<>();
    List<Ipv4Range> rawIpv4 = new ArrayList<>();
    List<Ipv6Range> rawIpv6 = new ArrayList<>();

    int entryCount = 0;
    int lineNum = 0;

    for (String rawLine : lines) {
      lineNum++;
      if (rawLine == null) {
        continue;
      }

      String trimmed = rawLine;
      int commentIdx = trimmed.indexOf('#');
      if (commentIdx != -1) {
        trimmed = trimmed.substring(0, commentIdx);
      }
      trimmed = trimmed.trim();
      if (trimmed.isEmpty()) {
        continue;
      }

      entryCount++;
      if (entryCount > MAX_ENTRIES) {
        errors.add(
            new ParseError(
                lineNum, rawLine, "Exceeded maximum allowed entries cap of " + MAX_ENTRIES));
        continue;
      }

      try {
        parseEntry(trimmed, rawIpv4, rawIpv6);
      } catch (IllegalArgumentException e) {
        errors.add(new ParseError(lineNum, rawLine, e.getMessage()));
      }
    }

    List<Ipv4Range> mergedIpv4 = mergeIpv4(rawIpv4);
    List<Ipv6Range> mergedIpv6 = mergeIpv6(rawIpv6);
    return new ParseResult(
        new CidrSet(mergedIpv4, mergedIpv6), Collections.unmodifiableList(errors));
  }

  private static void parseEntry(String entry, List<Ipv4Range> ipv4List, List<Ipv6Range> ipv6List) {
    String ipStr;
    int prefix;
    boolean hasSlash = entry.contains("/");

    if (hasSlash) {
      String[] parts = entry.split("/", 2);
      ipStr = parts[0].trim();
      String prefixStr = parts[1].trim();
      try {
        prefix = Integer.parseInt(prefixStr);
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Invalid CIDR prefix: '" + prefixStr + "'");
      }
    } else {
      ipStr = entry;
      prefix = -1; // Indicates bare address
    }

    byte[] ipBytes = parseLiteralBytes(ipStr);
    if (ipBytes == null) {
      throw new IllegalArgumentException("Invalid literal IP address: '" + ipStr + "'");
    }

    if (ipBytes.length == 4) {
      int effectivePrefix = (prefix == -1) ? 32 : prefix;
      if (effectivePrefix < MIN_IPV4_PREFIX || effectivePrefix > 32) {
        throw new IllegalArgumentException(
            "IPv4 prefix /"
                + effectivePrefix
                + " must be between /"
                + MIN_IPV4_PREFIX
                + " and /32");
      }

      long ipLong =
          (((long) (ipBytes[0] & 0xff)) << 24)
              | (((long) (ipBytes[1] & 0xff)) << 16)
              | (((long) (ipBytes[2] & 0xff)) << 8)
              | ((long) (ipBytes[3] & 0xff));

      long mask = effectivePrefix == 0 ? 0L : (0xFFFFFFFFL << (32 - effectivePrefix)) & 0xFFFFFFFFL;
      long start = ipLong & mask;
      long end = start | (~mask & 0xFFFFFFFFL);
      ipv4List.add(new Ipv4Range(start, end));
    } else if (ipBytes.length == 16) {
      // Check if IPv4-mapped
      if (isIpv4Mapped(ipBytes)) {
        int effectivePrefix = (prefix == -1) ? 32 : prefix;
        if (effectivePrefix < MIN_IPV4_PREFIX || effectivePrefix > 32) {
          throw new IllegalArgumentException(
              "IPv4-mapped prefix /"
                  + effectivePrefix
                  + " must be between /"
                  + MIN_IPV4_PREFIX
                  + " and /32");
        }
        long ipLong =
            (((long) (ipBytes[12] & 0xff)) << 24)
                | (((long) (ipBytes[13] & 0xff)) << 16)
                | (((long) (ipBytes[14] & 0xff)) << 8)
                | ((long) (ipBytes[15] & 0xff));
        long mask =
            effectivePrefix == 0 ? 0L : (0xFFFFFFFFL << (32 - effectivePrefix)) & 0xFFFFFFFFL;
        long start = ipLong & mask;
        long end = start | (~mask & 0xFFFFFFFFL);
        ipv4List.add(new Ipv4Range(start, end));
        return;
      }

      int effectivePrefix = (prefix == -1) ? 128 : prefix;
      if (effectivePrefix < MIN_IPV6_PREFIX || effectivePrefix > 128) {
        throw new IllegalArgumentException(
            "IPv6 prefix /"
                + effectivePrefix
                + " must be between /"
                + MIN_IPV6_PREFIX
                + " and /128");
      }

      BigInteger ipBig = new BigInteger(1, ipBytes);
      BigInteger mask =
          effectivePrefix == 0
              ? BigInteger.ZERO
              : BigInteger.ONE
                  .shiftLeft(effectivePrefix)
                  .subtract(BigInteger.ONE)
                  .shiftLeft(128 - effectivePrefix);
      BigInteger start = ipBig.and(mask);
      BigInteger hostMask =
          BigInteger.ONE.shiftLeft(128 - effectivePrefix).subtract(BigInteger.ONE);
      BigInteger end = start.or(hostMask);
      ipv6List.add(new Ipv6Range(start, end));
    }
  }

  private static List<Ipv4Range> mergeIpv4(List<Ipv4Range> list) {
    if (list.isEmpty()) {
      return Collections.emptyList();
    }
    List<Ipv4Range> sorted = new ArrayList<>(list);
    sorted.sort((a, b) -> Long.compare(a.start(), b.start()));

    List<Ipv4Range> merged = new ArrayList<>();
    Ipv4Range current = sorted.get(0);

    for (int i = 1; i < sorted.size(); i++) {
      Ipv4Range next = sorted.get(i);
      if (next.start() <= current.end() + 1) {
        current = new Ipv4Range(current.start(), Math.max(current.end(), next.end()));
      } else {
        merged.add(current);
        current = next;
      }
    }
    merged.add(current);
    return merged;
  }

  private static List<Ipv6Range> mergeIpv6(List<Ipv6Range> list) {
    if (list.isEmpty()) {
      return Collections.emptyList();
    }
    List<Ipv6Range> sorted = new ArrayList<>(list);
    sorted.sort((a, b) -> a.start().compareTo(b.start()));

    List<Ipv6Range> merged = new ArrayList<>();
    Ipv6Range current = sorted.get(0);

    for (int i = 1; i < sorted.size(); i++) {
      Ipv6Range next = sorted.get(i);
      if (next.start().compareTo(current.end().add(BigInteger.ONE)) <= 0) {
        current =
            new Ipv6Range(
                current.start(),
                current.end().compareTo(next.end()) >= 0 ? current.end() : next.end());
      } else {
        merged.add(current);
        current = next;
      }
    }
    merged.add(current);
    return merged;
  }

  /**
   * Pure literal IP address bytes parser supporting IPv4 and IPv6 without DNS lookups.
   *
   * @param text input IP text
   * @return 4-byte or 16-byte address, or null if invalid
   */
  public static byte[] parseLiteralBytes(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    String s = text.trim();
    int scopeIdx = s.indexOf('%');
    if (scopeIdx != -1) {
      s = s.substring(0, scopeIdx);
    }
    if (s.isEmpty()) {
      return null;
    }

    if (s.indexOf(':') == -1) {
      return parseIpv4Bytes(s);
    } else {
      return parseIpv6Bytes(s);
    }
  }

  private static byte[] parseIpv4Bytes(String s) {
    String[] parts = s.split("\\.", -1);
    if (parts.length != 4) {
      return null;
    }
    byte[] bytes = new byte[4];
    for (int i = 0; i < 4; i++) {
      String p = parts[i];
      if (p.isEmpty() || p.length() > 3) {
        return null;
      }
      for (int c = 0; c < p.length(); c++) {
        char ch = p.charAt(c);
        if (ch < '0' || ch > '9') {
          return null;
        }
      }
      try {
        int val = Integer.parseInt(p);
        if (val < 0 || val > 255) {
          return null;
        }
        bytes[i] = (byte) val;
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return bytes;
  }

  private static byte[] parseIpv6Bytes(String s) {
    // Check for IPv4 embedded at end (e.g. ::ffff:192.168.1.1)
    int lastColon = s.lastIndexOf(':');
    if (lastColon != -1 && s.indexOf('.', lastColon) != -1) {
      String v4Part = s.substring(lastColon + 1);
      byte[] v4Bytes = parseIpv4Bytes(v4Part);
      if (v4Bytes == null) {
        return null;
      }
      int hi = ((v4Bytes[0] & 0xff) << 8) | (v4Bytes[1] & 0xff);
      int lo = ((v4Bytes[2] & 0xff) << 8) | (v4Bytes[3] & 0xff);
      s = s.substring(0, lastColon + 1) + Integer.toHexString(hi) + ":" + Integer.toHexString(lo);
    }

    String[] parts = s.split("::", -1);
    if (parts.length > 2) {
      return null; // At most one "::" allowed
    }

    List<Integer> left = parseHexGroups(parts[0]);
    if (left == null) {
      return null;
    }

    List<Integer> right = Collections.emptyList();
    if (parts.length == 2) {
      right = parseHexGroups(parts[1]);
      if (right == null) {
        return null;
      }
    }

    int totalGroups = left.size() + right.size();
    if (parts.length == 1) {
      if (totalGroups != 8) {
        return null;
      }
    } else {
      if (totalGroups >= 8) {
        return null;
      }
    }

    int[] groups = new int[8];
    for (int i = 0; i < left.size(); i++) {
      groups[i] = left.get(i);
    }
    int zeros = 8 - totalGroups;
    for (int i = 0; i < right.size(); i++) {
      groups[left.size() + zeros + i] = right.get(i);
    }

    byte[] bytes = new byte[16];
    for (int i = 0; i < 8; i++) {
      bytes[i * 2] = (byte) ((groups[i] >> 8) & 0xff);
      bytes[i * 2 + 1] = (byte) (groups[i] & 0xff);
    }
    return bytes;
  }

  private static List<Integer> parseHexGroups(String s) {
    if (s.isEmpty()) {
      return Collections.emptyList();
    }
    String[] parts = s.split(":", -1);
    List<Integer> groups = new ArrayList<>(parts.length);
    for (String p : parts) {
      if (p.isEmpty() || p.length() > 4) {
        return null;
      }
      try {
        int val = Integer.parseInt(p, 16);
        if (val < 0 || val > 0xffff) {
          return null;
        }
        groups.add(val);
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return groups;
  }

  public record Ipv4Range(long start, long end) {}

  public record Ipv6Range(BigInteger start, BigInteger end) {}

  public record ParseResult(CidrSet set, List<ParseError> errors) {}

  public record ParseError(int lineNumber, String line, String message) {}
}
