package com.swiftlogin.core.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CidrSetTest {

  @Test
  void handlesIpv4RangesAndBoundaries() throws Exception {
    List<String> lines = List.of("192.168.1.0/24");
    CidrSet.ParseResult result = CidrSet.parse(lines);
    assertTrue(result.errors().isEmpty());
    CidrSet set = result.set();

    // First and last address in range
    assertTrue(set.contains(InetAddress.getByName("192.168.1.0")));
    assertTrue(set.contains(InetAddress.getByName("192.168.1.255")));
    assertTrue(set.contains(InetAddress.getByName("192.168.1.100")));

    // Outside range
    assertFalse(set.contains(InetAddress.getByName("192.168.0.255")));
    assertFalse(set.contains(InetAddress.getByName("192.168.2.0")));
  }

  @Test
  void handlesIpv6RangesAndBoundaries() throws Exception {
    List<String> lines = List.of("2001:db8:abcd::/48");
    CidrSet.ParseResult result = CidrSet.parse(lines);
    assertTrue(result.errors().isEmpty());
    CidrSet set = result.set();

    // Inside range (first and last)
    assertTrue(set.contains(InetAddress.getByName("2001:db8:abcd::")));
    assertTrue(set.contains(InetAddress.getByName("2001:db8:abcd:ffff:ffff:ffff:ffff:ffff")));
    assertTrue(set.contains(InetAddress.getByName("2001:db8:abcd:1234::1")));

    // Outside range
    assertFalse(set.contains(InetAddress.getByName("2001:db8:abce::")));
    assertFalse(set.contains(InetAddress.getByName("2001:db8:abcc:ffff:ffff:ffff:ffff:ffff")));
  }

  @Test
  void unwrapIpv4MappedIpv6() throws Exception {
    List<String> lines = List.of("10.0.0.0/8");
    CidrSet set = CidrSet.parse(lines).set();

    // Mapped address ::ffff:10.1.2.3
    byte[] mappedBytes = new byte[16];
    mappedBytes[10] = (byte) 0xff;
    mappedBytes[11] = (byte) 0xff;
    mappedBytes[12] = 10;
    mappedBytes[13] = 1;
    mappedBytes[14] = 2;
    mappedBytes[15] = 3;
    InetAddress mapped = InetAddress.getByAddress(mappedBytes);

    assertTrue(set.contains(mapped));

    // Mapped address outside
    mappedBytes[12] = 11;
    assertFalse(set.contains(InetAddress.getByAddress(mappedBytes)));
  }

  @Test
  void handlesBareAddresses() throws Exception {
    List<String> lines = List.of("1.2.3.4", "::1");
    CidrSet.ParseResult result = CidrSet.parse(lines);
    assertTrue(result.errors().isEmpty());
    CidrSet set = result.set();

    assertTrue(set.contains(InetAddress.getByName("1.2.3.4")));
    assertFalse(set.contains(InetAddress.getByName("1.2.3.5")));

    assertTrue(set.contains(InetAddress.getByName("::1")));
    assertFalse(set.contains(InetAddress.getByName("::2")));
  }

  @Test
  void handlesOverlappingAndAdjacentRanges() throws Exception {
    List<String> lines =
        List.of(
            "10.0.0.0/24",
            "10.0.0.128/25", // subset of previous
            "10.0.1.0/24" // adjacent
            );
    CidrSet.ParseResult result = CidrSet.parse(lines);
    assertTrue(result.errors().isEmpty());
    CidrSet set = result.set();

    // Merged into single range 10.0.0.0 - 10.0.1.255
    assertEquals(1, set.ipv4RangeCount());
    assertTrue(set.contains(InetAddress.getByName("10.0.0.1")));
    assertTrue(set.contains(InetAddress.getByName("10.0.0.200")));
    assertTrue(set.contains(InetAddress.getByName("10.0.1.50")));
    assertFalse(set.contains(InetAddress.getByName("10.0.2.1")));
  }

  @Test
  void ignoresCommentsAndBlankLines() throws Exception {
    List<String> lines =
        List.of(
            "# Whole line comment",
            "",
            "   ",
            "192.168.1.1 # Trailing comment",
            "# Another comment",
            "2001:db8::1 # Trailing v6 comment");
    CidrSet.ParseResult result = CidrSet.parse(lines);
    assertTrue(result.errors().isEmpty());
    CidrSet set = result.set();

    assertEquals(1, set.ipv4RangeCount());
    assertEquals(1, set.ipv6RangeCount());
    assertTrue(set.contains(InetAddress.getByName("192.168.1.1")));
    assertTrue(set.contains(InetAddress.getByName("2001:db8::1")));
  }

  @Test
  void reportsLineNumbersForErrors() {
    List<String> lines =
        List.of(
            "# line 1 comment",
            "192.168.1.1", // line 2 ok
            "not-an-ip", // line 3 error
            "10.0.0.0/7", // line 4 prefix too short (< 8)
            "2001:db8::/15", // line 5 prefix too short (< 16)
            "172.16.0.0/abc" // line 6 invalid prefix
            );
    CidrSet.ParseResult result = CidrSet.parse(lines);
    assertEquals(4, result.errors().size());

    assertEquals(3, result.errors().get(0).lineNumber());
    assertEquals("not-an-ip", result.errors().get(0).line());

    assertEquals(4, result.errors().get(1).lineNumber());
    assertTrue(result.errors().get(1).message().contains("between /8 and /32"));

    assertEquals(5, result.errors().get(2).lineNumber());
    assertTrue(result.errors().get(2).message().contains("between /16 and /128"));

    assertEquals(6, result.errors().get(3).lineNumber());
    assertTrue(result.errors().get(3).message().contains("Invalid CIDR prefix"));

    // Valid entry on line 2 still parsed
    assertEquals(1, result.set().ipv4RangeCount());
  }

  @Test
  void enforcesPrefixLimits() {
    // /8 for v4 is allowed, /7 is rejected
    assertTrue(CidrSet.parse(List.of("10.0.0.0/8")).errors().isEmpty());
    assertFalse(CidrSet.parse(List.of("10.0.0.0/7")).errors().isEmpty());

    // /16 for v6 is allowed, /15 is rejected
    assertTrue(CidrSet.parse(List.of("2001::/16")).errors().isEmpty());
    assertFalse(CidrSet.parse(List.of("2001::/15")).errors().isEmpty());
  }

  @Test
  void enforcesEntryCap() {
    List<String> lines = new ArrayList<>();
    // Over 500,000 entries
    for (int i = 0; i < 500_002; i++) {
      lines.add("10.0.0.1");
    }
    CidrSet.ParseResult result = CidrSet.parse(lines);
    // There should be errors for entries beyond 500,000
    assertEquals(2, result.errors().size());
    assertEquals(500001, result.errors().get(0).lineNumber());
    assertEquals(500002, result.errors().get(1).lineNumber());
  }
}
