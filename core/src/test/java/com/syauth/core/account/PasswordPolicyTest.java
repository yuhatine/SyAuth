package com.swiftlogin.core.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

  private final PasswordPolicy policy = new PasswordPolicy(8, 64);

  @Test
  void acceptsValidPassword() {
    Optional<PasswordIssue> issue = policy.check("Steve", "ValidP@ssw0rd".toCharArray());
    assertTrue(issue.isEmpty());
  }

  @Test
  void rejectsTooShortPassword() {
    Optional<PasswordIssue> issue = policy.check("Steve", "short".toCharArray());
    assertTrue(issue.isPresent());
    assertEquals(PasswordIssue.TOO_SHORT, issue.get());
  }

  @Test
  void rejectsTooLongPassword() {
    char[] longPassword = "a".repeat(65).toCharArray();
    Optional<PasswordIssue> issue = policy.check("Steve", longPassword);
    assertTrue(issue.isPresent());
    assertEquals(PasswordIssue.TOO_LONG, issue.get());
  }

  @Test
  void rejectsWhitespaceCharacters() {
    Optional<PasswordIssue> space = policy.check("Steve", "password with space".toCharArray());
    assertTrue(space.isPresent());
    assertEquals(PasswordIssue.CONTAINS_WHITESPACE, space.get());

    Optional<PasswordIssue> tab = policy.check("Steve", "password\twithtab".toCharArray());
    assertTrue(tab.isPresent());
    assertEquals(PasswordIssue.CONTAINS_WHITESPACE, tab.get());
  }

  @Test
  void rejectsPasswordMatchingPlayerNameCaseInsensitively() {
    Optional<PasswordIssue> exact = policy.check("StevePlayer", "StevePlayer".toCharArray());
    assertTrue(exact.isPresent());
    assertEquals(PasswordIssue.SAME_AS_NAME, exact.get());

    Optional<PasswordIssue> lower = policy.check("StevePlayer", "steveplayer".toCharArray());
    assertTrue(lower.isPresent());
    assertEquals(PasswordIssue.SAME_AS_NAME, lower.get());

    Optional<PasswordIssue> upper = policy.check("steveplayer", "STEVEPLAYER".toCharArray());
    assertTrue(upper.isPresent());
    assertEquals(PasswordIssue.SAME_AS_NAME, upper.get());
  }

  @Test
  void rejectsPasswordContainingPlayerNameWhenLongEnough() {
    PasswordPolicy strictPolicy = new PasswordPolicy(8, 64, true, false, java.util.Set.of());
    Optional<PasswordIssue> issue = strictPolicy.check("steve", "mysteve123".toCharArray());
    assertTrue(issue.isPresent());
    assertEquals(PasswordIssue.CONTAINS_NAME, issue.get());

    Optional<PasswordIssue> upper = strictPolicy.check("Steve", "123STEVE456".toCharArray());
    assertTrue(upper.isPresent());
    assertEquals(PasswordIssue.CONTAINS_NAME, upper.get());

    // Name under 3 chars is not checked for substring
    Optional<PasswordIssue> shortName = strictPolicy.check("ab", "xxabxx12345".toCharArray());
    assertTrue(shortName.isEmpty());
  }

  @Test
  void rejectsRepeatedCharacterPassword() {
    PasswordPolicy strictPolicy = new PasswordPolicy(8, 64, false, false, java.util.Set.of());
    Optional<PasswordIssue> issue = strictPolicy.check("steve", "aaaaaaaa".toCharArray());
    assertTrue(issue.isPresent());
    assertEquals(PasswordIssue.REPEATED_CHARACTER, issue.get());

    Optional<PasswordIssue> numbers = strictPolicy.check("steve", "11111111".toCharArray());
    assertTrue(numbers.isPresent());
    assertEquals(PasswordIssue.REPEATED_CHARACTER, numbers.get());
  }

  @Test
  void rejectsCommonBlacklistedPassword() {
    java.util.Set<String> blacklist = java.util.Set.of("password", "secret123");
    PasswordPolicy policyWithBlacklist = new PasswordPolicy(8, 64, false, true, blacklist);

    Optional<PasswordIssue> issue =
        policyWithBlacklist.check("steve", "Password".toCharArray()); // case-insensitive
    assertTrue(issue.isPresent());
    assertEquals(PasswordIssue.COMMON_PASSWORD, issue.get());

    Optional<PasswordIssue> issue2 = policyWithBlacklist.check("steve", "SECRET123".toCharArray());
    assertTrue(issue2.isPresent());
    assertEquals(PasswordIssue.COMMON_PASSWORD, issue2.get());
  }

  @Test
  void blacklistDisabledMeansNoCommonPasswordIssue() {
    java.util.Set<String> blacklist = java.util.Set.of("password");
    PasswordPolicy policyWithoutBlacklist = new PasswordPolicy(8, 64, false, false, blacklist);

    Optional<PasswordIssue> issue = policyWithoutBlacklist.check("steve", "password".toCharArray());
    assertTrue(issue.isEmpty());
  }

  @Test
  void enforcesStrictEvaluationOrder() {
    // 1. Too short takes precedence over all else
    java.util.Set<String> blacklist = java.util.Set.of("123", "aaaa", "steve");
    PasswordPolicy orderPolicy = new PasswordPolicy(8, 20, true, true, blacklist);

    assertEquals(
        PasswordIssue.TOO_SHORT, orderPolicy.check("steve", "aaaa".toCharArray()).orElse(null));

    // 2. Too long takes precedence over whitespace, contains-name, repeated-char, common
    char[] longRepeated = "a".repeat(25).toCharArray();
    assertEquals(PasswordIssue.TOO_LONG, orderPolicy.check("steve", longRepeated).orElse(null));

    // 3. Whitespace takes precedence over same-as-name, contains-name, repeated-char, common
    assertEquals(
        PasswordIssue.CONTAINS_WHITESPACE,
        orderPolicy.check("steve", "steve steve".toCharArray()).orElse(null));

    // 4. Same as name takes precedence over contains-name
    PasswordPolicy len5Policy = new PasswordPolicy(5, 20, true, true, java.util.Set.of("steve"));
    assertEquals(
        PasswordIssue.SAME_AS_NAME, len5Policy.check("steve", "steve".toCharArray()).orElse(null));

    // 5. Contains name takes precedence over repeated-char / common
    assertEquals(
        PasswordIssue.CONTAINS_NAME,
        orderPolicy.check("aaa", "aaaaaaaa".toCharArray()).orElse(null));

    // 6. Repeated character takes precedence over common password
    java.util.Set<String> blacklistRepeat = java.util.Set.of("11111111");
    PasswordPolicy repeatPolicy = new PasswordPolicy(8, 20, false, true, blacklistRepeat);
    assertEquals(
        PasswordIssue.REPEATED_CHARACTER,
        repeatPolicy.check("steve", "11111111".toCharArray()).orElse(null));
  }
}
