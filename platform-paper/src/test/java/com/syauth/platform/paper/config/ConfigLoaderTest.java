package com.syauth.platform.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ConfigLoaderTest {

  private YamlConfiguration parseYaml(String yaml) {
    YamlConfiguration config = new YamlConfiguration();
    try {
      config.load(new StringReader(yaml));
    } catch (Exception e) {
      throw new RuntimeException("Failed to parse test yaml", e);
    }
    return config;
  }

  private String validBaseYaml() {
    return """
        config-version: 3
        language: en
        auth:
          login-timeout-seconds: 60
          reminder-interval-seconds: 10
          max-failed-attempts: 5
          require-password-confirmation: true
          name-pattern: "^[A-Za-z0-9_]{3,16}$"
          password:
            min-length: 8
            max-length: 64
          extra-allowed-commands:
            - "/help"
            - "rules"
        hashing:
          memory-kib: 19456
          iterations: 2
          parallelism: 1
          threads: 0
          queue-size: 32
        storage:
          type: sqlite
          sqlite-file: accounts.db
        privacy:
          store-ip: true
        """;
  }

  @Test
  void loadsValidConfigurationSuccessfully() {
    ConfigLoadResult result = ConfigLoader.load(parseYaml(validBaseYaml()));
    assertTrue(result.isValid());
    assertTrue(result.config().isPresent());
    SyAuthConfig config = result.config().get();
    assertEquals("en", config.language());
    assertEquals(60, config.auth().loginTimeoutSeconds());
    assertEquals(10, config.auth().reminderIntervalSeconds());
    assertEquals(5, config.auth().maxFailedAttempts());
    assertTrue(config.auth().requirePasswordConfirmation());
    assertEquals(8, config.auth().password().minLength());
    assertEquals(64, config.auth().password().maxLength());
    assertTrue(config.auth().password().blacklist());
    assertTrue(config.auth().password().rejectNameSubstring());
    assertEquals(List.of("help", "rules"), config.auth().extraAllowedCommands());
    assertEquals(19456, config.hashing().memoryKib());
    assertEquals("sqlite", config.storage().type());
    assertEquals("accounts.db", config.storage().sqliteFile());
    assertTrue(config.privacy().storeIp());
  }

  @Test
  void validatesLoginTimeoutSeconds() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("auth.login-timeout-seconds", 9);
    ConfigLoadResult lowResult = ConfigLoader.load(low);
    assertFalse(lowResult.isValid());
    assertTrue(lowResult.errors().stream().anyMatch(e -> e.contains("auth.login-timeout-seconds")));

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("auth.login-timeout-seconds", 601);
    ConfigLoadResult highResult = ConfigLoader.load(high);
    assertFalse(highResult.isValid());
    assertTrue(
        highResult.errors().stream().anyMatch(e -> e.contains("auth.login-timeout-seconds")));

    YamlConfiguration boundaryMin = parseYaml(validBaseYaml());
    boundaryMin.set("auth.login-timeout-seconds", 10);
    boundaryMin.set("auth.reminder-interval-seconds", 5);
    assertTrue(ConfigLoader.load(boundaryMin).isValid());

    YamlConfiguration boundaryMax = parseYaml(validBaseYaml());
    boundaryMax.set("auth.login-timeout-seconds", 600);
    assertTrue(ConfigLoader.load(boundaryMax).isValid());
  }

  @Test
  void validatesReminderIntervalSeconds() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("auth.reminder-interval-seconds", 1);
    ConfigLoadResult lowResult = ConfigLoader.load(low);
    assertFalse(lowResult.isValid());
    assertTrue(
        lowResult.errors().stream().anyMatch(e -> e.contains("auth.reminder-interval-seconds")));

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("auth.reminder-interval-seconds", 61);
    ConfigLoadResult highResult = ConfigLoader.load(high);
    assertFalse(highResult.isValid());
    assertTrue(
        highResult.errors().stream().anyMatch(e -> e.contains("auth.reminder-interval-seconds")));

    YamlConfiguration greaterThanTimeout = parseYaml(validBaseYaml());
    greaterThanTimeout.set("auth.login-timeout-seconds", 20);
    greaterThanTimeout.set("auth.reminder-interval-seconds", 20);
    ConfigLoadResult gttResult = ConfigLoader.load(greaterThanTimeout);
    assertFalse(gttResult.isValid());
    assertTrue(
        gttResult.errors().stream().anyMatch(e -> e.contains("auth.reminder-interval-seconds")));
  }

  @Test
  void validatesMaxFailedAttempts() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("auth.max-failed-attempts", 0);
    assertFalse(ConfigLoader.load(low).isValid());

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("auth.max-failed-attempts", 21);
    assertFalse(ConfigLoader.load(high).isValid());

    YamlConfiguration valid = parseYaml(validBaseYaml());
    valid.set("auth.max-failed-attempts", 20);
    assertTrue(ConfigLoader.load(valid).isValid());
  }

  @Test
  void validatesNamePattern() {
    YamlConfiguration invalidRegex = parseYaml(validBaseYaml());
    invalidRegex.set("auth.name-pattern", "[a-z");
    ConfigLoadResult result = ConfigLoader.load(invalidRegex);
    assertFalse(result.isValid());
    assertTrue(result.errors().stream().anyMatch(e -> e.contains("auth.name-pattern")));

    YamlConfiguration emptyPattern = parseYaml(validBaseYaml());
    emptyPattern.set("auth.name-pattern", "");
    assertFalse(ConfigLoader.load(emptyPattern).isValid());
  }

  @Test
  void validatesPasswordLength() {
    YamlConfiguration minLow = parseYaml(validBaseYaml());
    minLow.set("auth.password.min-length", 5);
    assertFalse(ConfigLoader.load(minLow).isValid());

    YamlConfiguration minHigh = parseYaml(validBaseYaml());
    minHigh.set("auth.password.min-length", 65);
    assertFalse(ConfigLoader.load(minHigh).isValid());

    YamlConfiguration maxLow = parseYaml(validBaseYaml());
    maxLow.set("auth.password.min-length", 10);
    maxLow.set("auth.password.max-length", 9);
    assertFalse(ConfigLoader.load(maxLow).isValid());

    YamlConfiguration maxHigh = parseYaml(validBaseYaml());
    maxHigh.set("auth.password.max-length", 129);
    assertFalse(ConfigLoader.load(maxHigh).isValid());

    YamlConfiguration validEdge = parseYaml(validBaseYaml());
    validEdge.set("auth.password.min-length", 6);
    validEdge.set("auth.password.max-length", 128);
    assertTrue(ConfigLoader.load(validEdge).isValid());
  }

  @Test
  void normalizesExtraAllowedCommands() {
    YamlConfiguration config = parseYaml(validBaseYaml());
    config.set("auth.extra-allowed-commands", List.of("/LOGIN", "//register", "Rules", "   "));
    ConfigLoadResult result = ConfigLoader.load(config);
    assertTrue(result.isValid());
    assertEquals(
        List.of("login", "register", "rules"), result.config().get().auth().extraAllowedCommands());
  }

  @Test
  void validatesHashingParameters() {
    YamlConfiguration memLow = parseYaml(validBaseYaml());
    memLow.set("hashing.memory-kib", 8191);
    assertFalse(ConfigLoader.load(memLow).isValid());

    YamlConfiguration iterLow = parseYaml(validBaseYaml());
    iterLow.set("hashing.iterations", 0);
    assertFalse(ConfigLoader.load(iterLow).isValid());

    YamlConfiguration parLow = parseYaml(validBaseYaml());
    parLow.set("hashing.parallelism", 0);
    assertFalse(ConfigLoader.load(parLow).isValid());

    YamlConfiguration parHigh = parseYaml(validBaseYaml());
    parHigh.set("hashing.parallelism", 17);
    assertFalse(ConfigLoader.load(parHigh).isValid());

    YamlConfiguration threadsLow = parseYaml(validBaseYaml());
    threadsLow.set("hashing.threads", -1);
    assertFalse(ConfigLoader.load(threadsLow).isValid());

    YamlConfiguration threadsHigh = parseYaml(validBaseYaml());
    threadsHigh.set("hashing.threads", 17);
    assertFalse(ConfigLoader.load(threadsHigh).isValid());

    YamlConfiguration queueLow = parseYaml(validBaseYaml());
    queueLow.set("hashing.queue-size", 0);
    assertFalse(ConfigLoader.load(queueLow).isValid());

    YamlConfiguration queueHigh = parseYaml(validBaseYaml());
    queueHigh.set("hashing.queue-size", 1025);
    assertFalse(ConfigLoader.load(queueHigh).isValid());
  }

  @Test
  void validatesStorageParameters() {
    YamlConfiguration badType = parseYaml(validBaseYaml());
    badType.set("storage.type", "oracle");
    assertFalse(ConfigLoader.load(badType).isValid());

    YamlConfiguration separator1 = parseYaml(validBaseYaml());
    separator1.set("storage.sqlite-file", "folder/accounts.db");
    assertFalse(ConfigLoader.load(separator1).isValid());

    YamlConfiguration separator2 = parseYaml(validBaseYaml());
    separator2.set("storage.sqlite-file", "folder\\accounts.db");
    assertFalse(ConfigLoader.load(separator2).isValid());

    YamlConfiguration traversal = parseYaml(validBaseYaml());
    traversal.set("storage.sqlite-file", "../accounts.db");
    assertFalse(ConfigLoader.load(traversal).isValid());

    YamlConfiguration emptyFile = parseYaml(validBaseYaml());
    emptyFile.set("storage.sqlite-file", "");
    assertFalse(ConfigLoader.load(emptyFile).isValid());
  }

  @Test
  void handlesUnknownLanguageAsWarningFallback() {
    YamlConfiguration config = parseYaml(validBaseYaml());
    config.set("language", "de");
    ConfigLoadResult result = ConfigLoader.load(config);
    assertTrue(result.isValid());
    assertEquals("en", result.config().get().language());
    assertTrue(result.warnings().stream().anyMatch(w -> w.contains("language")));
  }

  @Test
  void collectsMultipleErrorsSimultaneously() {
    YamlConfiguration bad = parseYaml(validBaseYaml());
    bad.set("auth.max-failed-attempts", 99);
    bad.set("hashing.memory-kib", 4096);
    bad.set("storage.type", "postgresql");

    ConfigLoadResult result = ConfigLoader.load(bad);
    assertFalse(result.isValid());
    assertEquals(3, result.errors().size());
    assertTrue(result.errors().get(0).contains("auth.max-failed-attempts"));
    assertTrue(result.errors().get(1).contains("hashing.memory-kib"));
    assertTrue(result.errors().get(2).contains("storage.type"));
  }

  @Test
  void fallsBackToBundledDefaultsWhenKeysAreMissing() {
    YamlConfiguration emptyConfig = new YamlConfiguration();
    ConfigLoadResult result = ConfigLoader.load(emptyConfig);
    assertTrue(result.isValid());
    SyAuthConfig config = result.config().get();
    assertEquals(5, config.configVersion());
    assertEquals("en", config.language());
    assertEquals(60, config.auth().loginTimeoutSeconds());
    assertEquals(10, config.auth().reminderIntervalSeconds());
    assertEquals(5, config.auth().maxFailedAttempts());
    assertEquals(19456, config.hashing().memoryKib());
    assertEquals("sqlite", config.storage().type());
    assertEquals("accounts.db", config.storage().sqliteFile());
    assertTrue(config.ip().treatLoopbackAsUnusable());
    assertTrue(config.ip().exemptAddresses().isEmpty());
    assertFalse(config.session().enabled());
    assertEquals(10, config.session().timeoutMinutes());
  }

  @Test
  void validatesSessionTimeoutMinutes() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("session.timeout-minutes", 0);
    ConfigLoadResult lowResult = ConfigLoader.load(low);
    assertFalse(lowResult.isValid());
    assertTrue(lowResult.errors().stream().anyMatch(e -> e.contains("session.timeout-minutes")));

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("session.timeout-minutes", 1441);
    ConfigLoadResult highResult = ConfigLoader.load(high);
    assertFalse(highResult.isValid());
    assertTrue(highResult.errors().stream().anyMatch(e -> e.contains("session.timeout-minutes")));

    YamlConfiguration validMin = parseYaml(validBaseYaml());
    validMin.set("session.timeout-minutes", 1);
    assertTrue(ConfigLoader.load(validMin).isValid());

    YamlConfiguration validMax = parseYaml(validBaseYaml());
    validMax.set("session.timeout-minutes", 1440);
    assertTrue(ConfigLoader.load(validMax).isValid());
  }

  @Test
  void loadsIpAndSessionConfigOptions() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    cfg.set("ip.treat-loopback-as-unusable", false);
    cfg.set("ip.exempt-addresses", List.of("127.0.0.1", "10.0.0.1"));
    cfg.set("session.enabled", true);
    cfg.set("session.timeout-minutes", 30);

    ConfigLoadResult result = ConfigLoader.load(cfg);
    assertTrue(result.isValid());
    SyAuthConfig config = result.config().get();
    assertFalse(config.ip().treatLoopbackAsUnusable());
    assertEquals(List.of("127.0.0.1", "10.0.0.1"), config.ip().exemptAddresses());
    assertTrue(config.session().enabled());
    assertEquals(30, config.session().timeoutMinutes());
  }

  @Test
  void loadsBruteForceConfigDefaults() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    ConfigLoadResult result = ConfigLoader.load(cfg);
    assertTrue(result.isValid());
    SyAuthConfig config = result.config().get();
    assertTrue(config.bruteForce().enabled());
    assertEquals(600, config.bruteForce().windowSeconds());
    assertEquals(2, config.bruteForce().backoffMultiplier());
    assertEquals(3600, config.bruteForce().maxLockSeconds());
    assertEquals(5, config.bruteForce().nameIp().maxFailures());
    assertEquals(60, config.bruteForce().nameIp().baseLockSeconds());
    assertEquals(15, config.bruteForce().ip().maxFailures());
    assertEquals(120, config.bruteForce().ip().baseLockSeconds());
    assertEquals(30, config.bruteForce().name().maxFailures());
    assertEquals(60, config.bruteForce().name().baseLockSeconds());
  }

  @Test
  void validatesBruteForceConfigRanges() {
    YamlConfiguration lowWindow = parseYaml(validBaseYaml());
    lowWindow.set("brute-force.window-seconds", 5);
    assertFalse(ConfigLoader.load(lowWindow).isValid());

    YamlConfiguration highWindow = parseYaml(validBaseYaml());
    highWindow.set("brute-force.window-seconds", 86401);
    assertFalse(ConfigLoader.load(highWindow).isValid());

    YamlConfiguration lowBackoff = parseYaml(validBaseYaml());
    lowBackoff.set("brute-force.backoff-multiplier", 0);
    assertFalse(ConfigLoader.load(lowBackoff).isValid());

    YamlConfiguration lowMaxFailures = parseYaml(validBaseYaml());
    lowMaxFailures.set("brute-force.name-ip.max-failures", 0);
    assertFalse(ConfigLoader.load(lowMaxFailures).isValid());
  }

  @Test
  void loadsRegistrationConfigDefaults() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    ConfigLoadResult result = ConfigLoader.load(cfg);
    assertTrue(result.isValid());
    assertEquals(3, result.config().get().registration().maxAccountsPerIp());
  }

  @Test
  void validatesRegistrationMaxAccountsPerIpRanges() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("registration.max-accounts-per-ip", -1);
    assertFalse(ConfigLoader.load(low).isValid());

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("registration.max-accounts-per-ip", 51);
    assertFalse(ConfigLoader.load(high).isValid());

    YamlConfiguration validZero = parseYaml(validBaseYaml());
    validZero.set("registration.max-accounts-per-ip", 0);
    assertTrue(ConfigLoader.load(validZero).isValid());

    YamlConfiguration validFifty = parseYaml(validBaseYaml());
    validFifty.set("registration.max-accounts-per-ip", 50);
    assertTrue(ConfigLoader.load(validFifty).isValid());
  }

  @Test
  void validatesRegistrationLimitRequiresStoreIp() {
    YamlConfiguration invalid = parseYaml(validBaseYaml());
    invalid.set("registration.max-accounts-per-ip", 3);
    invalid.set("privacy.store-ip", false);
    ConfigLoadResult result = ConfigLoader.load(invalid);
    assertFalse(result.isValid());
    assertTrue(
        result.errors().stream()
            .anyMatch(
                e ->
                    e.contains("registration.max-accounts-per-ip")
                        && e.contains("privacy.store-ip")));

    YamlConfiguration validDisabledLimit = parseYaml(validBaseYaml());
    validDisabledLimit.set("registration.max-accounts-per-ip", 0);
    validDisabledLimit.set("privacy.store-ip", false);
    assertTrue(ConfigLoader.load(validDisabledLimit).isValid());
  }

  @Test
  void loadsCustomPasswordPolicyOptions() {
    YamlConfiguration yaml = parseYaml(validBaseYaml());
    yaml.set("auth.password.blacklist", false);
    yaml.set("auth.password.reject-name-substring", false);
    ConfigLoadResult result = ConfigLoader.load(yaml);
    assertTrue(result.isValid());
    SyAuthConfig config = result.config().orElseThrow();
    assertFalse(config.auth().password().blacklist());
    assertFalse(config.auth().password().rejectNameSubstring());
  }

  @Test
  void validatesAuditConfig() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("audit.retention-days", 0);
    assertFalse(ConfigLoader.load(low).isValid());

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("audit.retention-days", 3651);
    assertFalse(ConfigLoader.load(high).isValid());

    YamlConfiguration valid = parseYaml(validBaseYaml());
    valid.set("audit.enabled", false);
    valid.set("audit.retention-days", 180);
    ConfigLoadResult result = ConfigLoader.load(valid);
    assertTrue(result.isValid());
    SyAuthConfig config = result.config().orElseThrow();
    assertFalse(config.audit().enabled());
    assertEquals(180, config.audit().retentionDays());
  }

  @Test
  void loadsAntiBotDefaults() {
    ConfigLoadResult result = ConfigLoader.load(parseYaml(validBaseYaml()));
    assertTrue(result.isValid());
    SyAuthConfig.AntiBotConfig antiBot = result.config().orElseThrow().antiBot();
    assertTrue(antiBot.enabled());
    assertEquals("enforce", antiBot.mode());
    assertEquals("strict", antiBot.preset());
    assertEquals(0, antiBot.challengeThreshold());
    assertEquals(0, antiBot.denyThreshold());
    assertEquals("anti-bot/allowlist.txt", antiBot.lists().allowlistFile());
    assertEquals(60, antiBot.joinRate().windowSeconds());
    assertTrue(antiBot.names().seriesDetection());
    assertEquals(600, antiBot.names().seriesWindowSeconds());
    assertEquals(3, antiBot.client().brandCheckDelaySeconds());
    assertEquals(5, antiBot.challenge().codeLength());
    assertEquals(30, antiBot.challenge().ttlSeconds());
    assertEquals(3, antiBot.challenge().maxAttempts());
    assertTrue(antiBot.attackMode().enabled());
    assertEquals(120, antiBot.attackMode().cooldownSeconds());
    assertTrue(antiBot.weights().isEmpty());
  }

  @Test
  void validatesAntiBotPresetAndMode() {
    YamlConfiguration badPreset = parseYaml(validBaseYaml());
    badPreset.set("anti-bot.preset", "ultra");
    assertFalse(ConfigLoader.load(badPreset).isValid());

    YamlConfiguration goodPreset = parseYaml(validBaseYaml());
    goodPreset.set("anti-bot.preset", "paranoid");
    assertTrue(ConfigLoader.load(goodPreset).isValid());

    YamlConfiguration badMode = parseYaml(validBaseYaml());
    badMode.set("anti-bot.mode", "invalid_mode");
    assertFalse(ConfigLoader.load(badMode).isValid());

    YamlConfiguration goodMode = parseYaml(validBaseYaml());
    goodMode.set("anti-bot.mode", "observe");
    assertTrue(ConfigLoader.load(goodMode).isValid());
  }

  @Test
  void validatesAntiBotListPaths() {
    YamlConfiguration dotDot = parseYaml(validBaseYaml());
    dotDot.set("anti-bot.lists.allowlist-file", "../secret.txt");
    assertFalse(ConfigLoader.load(dotDot).isValid());

    YamlConfiguration blank = parseYaml(validBaseYaml());
    blank.set("anti-bot.lists.blocklist-file", "");
    assertFalse(ConfigLoader.load(blank).isValid());
  }

  @Test
  void validatesAntiBotNumericRanges() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.join-rate.window-seconds", 5); // < 10
    assertFalse(ConfigLoader.load(cfg).isValid());

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.client.brand-check-delay-seconds", 35); // > 30
    assertFalse(ConfigLoader.load(cfg).isValid());

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.challenge.code-length", 3); // < 4
    assertFalse(ConfigLoader.load(cfg).isValid());

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.challenge.ttl-seconds", 150); // > 120
    assertFalse(ConfigLoader.load(cfg).isValid());

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.challenge.max-attempts", 0); // < 1
    assertFalse(ConfigLoader.load(cfg).isValid());

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.attack-mode.cooldown-seconds", 10); // < 30
    assertFalse(ConfigLoader.load(cfg).isValid());
  }

  @Test
  void validatesAntiBotNamesPatterns() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.names.suspicious-patterns", List.of("[a-z", "^bot.*"));
    ConfigLoadResult result = ConfigLoader.load(cfg);
    assertFalse(result.isValid());
    assertTrue(result.errors().stream().anyMatch(e -> e.contains("invalid regular expression")));
  }

  @Test
  void validatesAntiBotWeights() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.weights.unknown-signal", 50);
    ConfigLoadResult badSignal = ConfigLoader.load(cfg);
    assertFalse(badSignal.isValid());
    assertTrue(badSignal.errors().stream().anyMatch(e -> e.contains("unknown signal code")));

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.weights.greylist", 250); // > 200
    ConfigLoadResult badWeight = ConfigLoader.load(cfg);
    assertFalse(badWeight.isValid());
    assertTrue(badWeight.errors().stream().anyMatch(e -> e.contains("between -100 and 200")));

    cfg = parseYaml(validBaseYaml());
    cfg.set("anti-bot.weights.greylist", 30);
    cfg.set("anti-bot.weights.trusted-return", -50);
    ConfigLoadResult goodWeight = ConfigLoader.load(cfg);
    assertTrue(goodWeight.isValid());
    assertEquals(30, goodWeight.config().orElseThrow().antiBot().weights().get("greylist"));
    assertEquals(-50, goodWeight.config().orElseThrow().antiBot().weights().get("trusted-return"));
  }

  @Test
  void loadsBedrockDefaultsWhenSectionAbsent() {
    ConfigLoadResult result = ConfigLoader.load(parseYaml(validBaseYaml()));
    assertTrue(result.isValid());
    SyAuthConfig.BedrockConfig bedrock = result.config().orElseThrow().bedrock();
    assertTrue(bedrock.enabled());
    assertTrue(bedrock.autoRegister());
    assertTrue(bedrock.autoLogin());
    assertTrue(bedrock.requireFloodgate());
    assertTrue(bedrock.identity().useFloodgateUuid());
    assertTrue(bedrock.identity().preventNameCollision());
    assertTrue(bedrock.security().generateRandomPassword());
    assertTrue(bedrock.security().neverLogGeneratedPassword());
    assertEquals(32, bedrock.security().passwordLength());
    assertTrue(bedrock.behavior().bypassPasswordLogin());
    assertTrue(bedrock.behavior().bypassLoginDialog());
  }

  @Test
  void readsConfiguredBedrockSettings() {
    YamlConfiguration cfg = parseYaml(validBaseYaml());
    cfg.set("bedrock.enabled", true);
    cfg.set("bedrock.auto-register", true);
    cfg.set("bedrock.auto-login", true);
    cfg.set("bedrock.identity.prevent-name-collision", false);
    cfg.set("bedrock.security.password-length", 48);
    ConfigLoadResult result = ConfigLoader.load(cfg);
    assertTrue(result.isValid());
    SyAuthConfig.BedrockConfig bedrock = result.config().orElseThrow().bedrock();
    assertFalse(bedrock.identity().preventNameCollision());
    assertEquals(48, bedrock.security().passwordLength());
  }

  @Test
  void rejectsInsecureBedrockSettings() {
    YamlConfiguration noFloodgate = parseYaml(validBaseYaml());
    noFloodgate.set("bedrock.require-floodgate", false);
    ConfigLoadResult r1 = ConfigLoader.load(noFloodgate);
    assertFalse(r1.isValid());
    assertTrue(r1.errors().stream().anyMatch(e -> e.contains("bedrock.require-floodgate")));

    YamlConfiguration noUuid = parseYaml(validBaseYaml());
    noUuid.set("bedrock.identity.use-floodgate-uuid", false);
    ConfigLoadResult r2 = ConfigLoader.load(noUuid);
    assertFalse(r2.isValid());
    assertTrue(r2.errors().stream().anyMatch(e -> e.contains("use-floodgate-uuid")));

    YamlConfiguration logPasswords = parseYaml(validBaseYaml());
    logPasswords.set("bedrock.security.never-log-generated-password", false);
    ConfigLoadResult r3 = ConfigLoader.load(logPasswords);
    assertFalse(r3.isValid());
    assertTrue(r3.errors().stream().anyMatch(e -> e.contains("never-log-generated-password")));

    YamlConfiguration noRandom = parseYaml(validBaseYaml());
    noRandom.set("bedrock.security.generate-random-password", false);
    ConfigLoadResult r4 = ConfigLoader.load(noRandom);
    assertFalse(r4.isValid());
    assertTrue(r4.errors().stream().anyMatch(e -> e.contains("generate-random-password")));
  }

  @Test
  void validatesBedrockPasswordLength() {
    YamlConfiguration low = parseYaml(validBaseYaml());
    low.set("bedrock.security.password-length", 15);
    ConfigLoadResult r1 = ConfigLoader.load(low);
    assertFalse(r1.isValid());
    assertTrue(r1.errors().stream().anyMatch(e -> e.contains("bedrock.security.password-length")));

    YamlConfiguration high = parseYaml(validBaseYaml());
    high.set("bedrock.security.password-length", 65);
    ConfigLoadResult r2 = ConfigLoader.load(high);
    assertFalse(r2.isValid());
    assertTrue(r2.errors().stream().anyMatch(e -> e.contains("bedrock.security.password-length")));

    YamlConfiguration belowMin = parseYaml(validBaseYaml());
    belowMin.set("auth.password.min-length", 20);
    belowMin.set("auth.password.max-length", 64);
    belowMin.set("bedrock.security.password-length", 16);
    ConfigLoadResult r3 = ConfigLoader.load(belowMin);
    assertFalse(r3.isValid());
    assertTrue(r3.errors().stream().anyMatch(e -> e.contains("auth.password.min-length")));
  }

  @Test
  void warnsOnRiskyBedrockCombinations() {
    YamlConfiguration noAutoLogin = parseYaml(validBaseYaml());
    noAutoLogin.set("bedrock.auto-login", false);
    ConfigLoadResult r1 = ConfigLoader.load(noAutoLogin);
    assertTrue(r1.isValid());
    assertTrue(r1.warnings().stream().anyMatch(w -> w.contains("bedrock.auto-login")));

    YamlConfiguration noBypass = parseYaml(validBaseYaml());
    noBypass.set("bedrock.behavior.bypass-password-login", false);
    ConfigLoadResult r2 = ConfigLoader.load(noBypass);
    assertTrue(r2.isValid());
    assertTrue(r2.warnings().stream().anyMatch(w -> w.contains("bypass-password-login")));
  }

  @Test
  void disabledBedrockIgnoresInvariantChecks() {
    YamlConfiguration disabled = parseYaml(validBaseYaml());
    disabled.set("bedrock.enabled", false);
    disabled.set("bedrock.require-floodgate", false);
    disabled.set("bedrock.identity.use-floodgate-uuid", false);
    disabled.set("bedrock.security.never-log-generated-password", false);
    ConfigLoadResult result = ConfigLoader.load(disabled);
    assertTrue(result.isValid(), "errors: " + result.errors());
    assertFalse(result.config().orElseThrow().bedrock().enabled());
  }

  @Test
  void loadsValidMysqlConfiguration() {
    YamlConfiguration mysql = parseYaml(validBaseYaml());
    mysql.set("storage.type", "mysql");
    mysql.set("storage.mysql.host", "db.internal");
    mysql.set("storage.mysql.port", 3307);
    mysql.set("storage.mysql.database", "syauth");
    mysql.set("storage.mysql.username", "syauth");
    mysql.set("storage.mysql.password", "secret");
    mysql.set("storage.mysql.parameters", "useSSL=false&serverTimezone=UTC");
    mysql.set("storage.mysql.pool.maximum-pool-size", 8);
    mysql.set("storage.mysql.pool.minimum-idle", 2);
    mysql.set("storage.mysql.pool.connection-timeout", 5000);
    mysql.set("storage.mysql.pool.idle-timeout", 600000);
    mysql.set("storage.mysql.pool.max-lifetime", 1800000);
    ConfigLoadResult result = ConfigLoader.load(mysql);
    assertTrue(result.isValid(), "errors: " + result.errors());
    SyAuthConfig config = result.config().orElseThrow();
    assertTrue(config.storage().isMysql());
    com.syauth.core.storage.DatabaseConfig db =
        config.storage().toDatabaseConfig(java.nio.file.Path.of("plugins/SyAuth"));
    com.syauth.core.storage.MysqlSettings settings = db.requireMysql();
    assertEquals("db.internal", settings.host());
    assertEquals(3307, settings.port());
    assertEquals("secret", settings.password());
    assertEquals(8, settings.pool().maximumPoolSize());
    assertTrue(settings.jdbcUrl().contains("characterEncoding=UTF-8"));
    // Passwords never appear in diagnostics.
    assertFalse(settings.toString().contains("secret"));
  }

  @Test
  void rejectsInvalidMysqlSettings() {
    YamlConfiguration blankHost = parseYaml(validBaseYaml());
    blankHost.set("storage.type", "mysql");
    blankHost.set("storage.mysql.host", "  ");
    ConfigLoadResult r1 = ConfigLoader.load(blankHost);
    assertFalse(r1.isValid());
    assertTrue(r1.errors().stream().anyMatch(e -> e.contains("storage.mysql.host")));

    YamlConfiguration badPort = parseYaml(validBaseYaml());
    badPort.set("storage.type", "mysql");
    badPort.set("storage.mysql.port", 70000);
    ConfigLoadResult r2 = ConfigLoader.load(badPort);
    assertFalse(r2.isValid());
    assertTrue(r2.errors().stream().anyMatch(e -> e.contains("storage.mysql.port")));

    YamlConfiguration badDatabase = parseYaml(validBaseYaml());
    badDatabase.set("storage.type", "mysql");
    badDatabase.set("storage.mysql.database", "bad/name");
    ConfigLoadResult r3 = ConfigLoader.load(badDatabase);
    assertFalse(r3.isValid());
    assertTrue(r3.errors().stream().anyMatch(e -> e.contains("storage.mysql.database")));

    YamlConfiguration badPool = parseYaml(validBaseYaml());
    badPool.set("storage.type", "mysql");
    badPool.set("storage.mysql.pool.maximum-pool-size", 100);
    ConfigLoadResult r4 = ConfigLoader.load(badPool);
    assertFalse(r4.isValid());
    assertTrue(r4.errors().stream().anyMatch(e -> e.contains("maximum-pool-size")));

    YamlConfiguration badPoolIdle = parseYaml(validBaseYaml());
    badPoolIdle.set("storage.type", "mysql");
    badPoolIdle.set("storage.mysql.pool.minimum-idle", 20);
    ConfigLoadResult r5 = ConfigLoader.load(badPoolIdle);
    assertFalse(r5.isValid());
    assertTrue(r5.errors().stream().anyMatch(e -> e.contains("minimum-idle")));

    YamlConfiguration badParams = parseYaml(validBaseYaml());
    badParams.set("storage.type", "mysql");
    badParams.set("storage.mysql.parameters", "jdbc:mysql://evil/x");
    ConfigLoadResult r6 = ConfigLoader.load(badParams);
    assertFalse(r6.isValid());
    assertTrue(r6.errors().stream().anyMatch(e -> e.contains("storage.mysql.parameters")));
  }

  @Test
  void validatesCrossServerSessionSettings() {
    YamlConfiguration withoutEnabled = parseYaml(validBaseYaml());
    withoutEnabled.set("session.share-across-servers", true);
    withoutEnabled.set("session.enabled", false);
    ConfigLoadResult r1 = ConfigLoader.load(withoutEnabled);
    assertFalse(r1.isValid());
    assertTrue(r1.errors().stream().anyMatch(e -> e.contains("share-across-servers")));

    YamlConfiguration insecureTokens = parseYaml(validBaseYaml());
    insecureTokens.set("session.enabled", true);
    insecureTokens.set("session.share-across-servers", true);
    insecureTokens.set("session.security.use-secure-session-tokens", false);
    ConfigLoadResult r2 = ConfigLoader.load(insecureTokens);
    assertFalse(r2.isValid());
    assertTrue(r2.errors().stream().anyMatch(e -> e.contains("use-secure-session-tokens")));

    YamlConfiguration ipChange = parseYaml(validBaseYaml());
    ipChange.set("session.enabled", true);
    ipChange.set("session.share-across-servers", true);
    ipChange.set("privacy.store-ip", false);
    ipChange.set("session.invalidate-on-ip-change", true);
    ConfigLoadResult r3 = ConfigLoader.load(ipChange);
    assertFalse(r3.isValid());
    assertTrue(r3.errors().stream().anyMatch(e -> e.contains("invalidate-on-ip-change")));

    YamlConfiguration withSqlite = parseYaml(validBaseYaml());
    withSqlite.set("session.enabled", true);
    withSqlite.set("session.share-across-servers", true);
    ConfigLoadResult r4 = ConfigLoader.load(withSqlite);
    assertTrue(r4.isValid());
    assertTrue(r4.warnings().stream().anyMatch(w -> w.contains("shared database")));
  }

  @Test
  void loadsDialogDefaultsAndOverrides() {
    ConfigLoadResult defaults = ConfigLoader.load(parseYaml(validBaseYaml()));
    assertTrue(defaults.isValid());
    SyAuthConfig.DialogConfig dialog = defaults.config().orElseThrow().dialog();
    assertTrue(dialog.enabled());
    assertTrue(dialog.autoOpen());
    assertTrue(dialog.reopenOnFailure());
    assertTrue(dialog.behavior().allowCommandFallback());
    assertEquals("SyAuth Login", dialog.login().title());
    assertEquals("SyAuth Registration", dialog.register().title());

    YamlConfiguration disabled = parseYaml(validBaseYaml());
    disabled.set("dialog.enabled", false);
    ConfigLoadResult off = ConfigLoader.load(disabled);
    assertTrue(off.isValid());
    assertFalse(off.config().orElseThrow().dialog().enabled());

    YamlConfiguration blankTitle = parseYaml(validBaseYaml());
    blankTitle.set("dialog.login.title", "   ");
    ConfigLoadResult blank = ConfigLoader.load(blankTitle);
    assertFalse(blank.isValid());
    assertTrue(blank.errors().stream().anyMatch(e -> e.contains("dialog.login.title")));
  }

  @Test
  void bundledConfigYmlIsValidAndVersionFive() throws Exception {
    YamlConfiguration bundled = new YamlConfiguration();
    try (var in = getClass().getResourceAsStream("/config.yml")) {
      assertTrue(in != null, "bundled config.yml must be on the classpath");
      bundled.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
    }
    assertEquals(5, bundled.getInt("config-version"));
    assertEquals(5, ConfigLoader.BUNDLED_CONFIG_VERSION);
    ConfigLoadResult result = ConfigLoader.load(bundled);
    assertTrue(result.isValid(), "bundled config.yml errors: " + result.errors());
    assertTrue(result.warnings().isEmpty(), "bundled config.yml warnings: " + result.warnings());
    SyAuthConfig.BedrockConfig bedrock = result.config().orElseThrow().bedrock();
    assertTrue(bedrock.enabled());
    assertTrue(bedrock.autoLogin());
    assertTrue(bedrock.requireFloodgate());
  }
}
