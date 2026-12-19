package com.swiftlogin.core.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class IpPolicyTest {

  @Test
  void handlesIpv4Addresses() throws Exception {
    IpPolicy policy = new IpPolicy(true, List.of());
    InetAddress addr = InetAddress.getByName("198.51.100.42");

    assertEquals("198.51.100.42", IpPolicy.exact(addr));
    assertEquals(Optional.of("198.51.100.42"), policy.key(addr));
  }

  @Test
  void unwrapsIpv4MappedIpv6() throws Exception {
    IpPolicy policy = new IpPolicy(true, List.of());
    byte[] mappedBytes = new byte[16];
    mappedBytes[10] = (byte) 0xff;
    mappedBytes[11] = (byte) 0xff;
    mappedBytes[12] = (byte) 192;
    mappedBytes[13] = 0;
    mappedBytes[14] = 2;
    mappedBytes[15] = 1;
    InetAddress addr = InetAddress.getByAddress(mappedBytes);

    assertEquals("192.0.2.1", IpPolicy.exact(addr));
    assertEquals(Optional.of("192.0.2.1"), policy.key(addr));
  }

  @Test
  void groupsIpv6BySlash64() throws Exception {
    IpPolicy policy = new IpPolicy(true, List.of());

    InetAddress addr1 = InetAddress.getByName("2001:db8:abcd:0012:0000:0000:0000:0001");
    InetAddress addr2 = InetAddress.getByName("2001:db8:abcd:0012:ffff:ffff:ffff:ffff");
    InetAddress addr3 = InetAddress.getByName("2001:db8:abcd:0013:0000:0000:0000:0001");

    Optional<String> key1 = policy.key(addr1);
    Optional<String> key2 = policy.key(addr2);
    Optional<String> key3 = policy.key(addr3);

    assertTrue(key1.isPresent());
    assertEquals(key1, key2);
    assertFalse(key1.equals(key3));
    assertEquals("v6:2001:db8:abcd:12", key1.get());
  }

  @Test
  void handlesLoopbackAccordingToConfig() throws Exception {
    InetAddress loopback = InetAddress.getByName("127.0.0.1");
    InetAddress loopback6 = InetAddress.getByName("::1");

    IpPolicy unusable = new IpPolicy(true, List.of());
    assertTrue(unusable.key(loopback).isEmpty());
    assertTrue(unusable.key(loopback6).isEmpty());

    IpPolicy usable = new IpPolicy(false, List.of());
    assertEquals(Optional.of("127.0.0.1"), usable.key(loopback));
    assertTrue(usable.key(loopback6).isPresent());
  }

  @Test
  void removesScopeIdFromIpv6() throws Exception {
    byte[] v6Bytes = new byte[16];
    v6Bytes[0] = (byte) 0xfe;
    v6Bytes[1] = (byte) 0x80;
    v6Bytes[15] = 1;
    Inet6Address scopedAddr = Inet6Address.getByAddress("fe80::1", v6Bytes, 3);

    String exact = IpPolicy.exact(scopedAddr);
    assertFalse(exact.contains("%"));
    assertTrue(exact.startsWith("fe80:"));
  }

  @Test
  void excludesExemptAddresses() throws Exception {
    IpPolicy policy = new IpPolicy(true, List.of("198.51.100.10", "2001:db8::1"));

    InetAddress exemptV4 = InetAddress.getByName("198.51.100.10");
    InetAddress nonExemptV4 = InetAddress.getByName("198.51.100.11");

    assertTrue(policy.key(exemptV4).isEmpty());
    assertEquals(Optional.of("198.51.100.11"), policy.key(nonExemptV4));
  }

  @Test
  void treatsAnyLocalAndMulticastAsUnusable() throws Exception {
    IpPolicy policy = new IpPolicy(false, List.of());

    InetAddress any = InetAddress.getByName("0.0.0.0");
    InetAddress multicast = InetAddress.getByName("224.0.0.1");

    assertTrue(policy.key(any).isEmpty());
    assertTrue(policy.key(multicast).isEmpty());
  }

  @Test
  void keyFromTextParsesLiteralIpsWithoutDns() {
    IpPolicy policy = new IpPolicy(true, List.of());

    assertEquals(Optional.of("198.51.100.42"), policy.keyFromText("198.51.100.42"));
    assertEquals(Optional.of("v6:2001:db8:abcd:12"), policy.keyFromText("2001:db8:abcd:12::1"));
    assertEquals(
        Optional.of("v6:2001:db8:abcd:12"), policy.keyFromText("2001:db8:abcd:12::1%eth0"));

    assertTrue(policy.keyFromText("localhost").isEmpty());
    assertTrue(policy.keyFromText("").isEmpty());
    assertTrue(policy.keyFromText("   ").isEmpty());
    assertTrue(policy.keyFromText(null).isEmpty());
    assertTrue(policy.keyFromText("not-an-ip").isEmpty());
    assertTrue(policy.keyFromText("999.999.999.999").isEmpty());
    assertTrue(policy.keyFromText("1.2.3.4.5").isEmpty());
    assertTrue(policy.keyFromText(":::").isEmpty());
  }

  @Test
  void keyFromTextRespectsPolicy() {
    IpPolicy unusable = new IpPolicy(true, List.of("198.51.100.10"));
    assertTrue(unusable.keyFromText("127.0.0.1").isEmpty());
    assertTrue(unusable.keyFromText("::1").isEmpty());
    assertTrue(unusable.keyFromText("198.51.100.10").isEmpty());

    IpPolicy usable = new IpPolicy(false, List.of());
    assertEquals(Optional.of("127.0.0.1"), usable.keyFromText("127.0.0.1"));
  }
}
