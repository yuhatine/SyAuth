package com.syauth.platform.paper.config;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public record SyAuthConfig(
    int configVersion,
    String language,
    AuthConfig auth,
    HashingConfig hashing,
    StorageConfig storage,
    PrivacyConfig privacy,
    IpConfig ip,
    SessionConfig session,
    BruteForceConfig bruteForce,
    RegistrationConfig registration,
    AuditConfig audit,
    AntiBotConfig antiBot,
    BedrockConfig bedrock) {

  public SyAuthConfig {
    Objects.requireNonNull(language, "language cannot be null");
    Objects.requireNonNull(auth, "auth cannot be null");
    Objects.requireNonNull(hashing, "hashing cannot be null");
    Objects.requireNonNull(storage, "storage cannot be null");
    Objects.requireNonNull(privacy, "privacy cannot be null");
    Objects.requireNonNull(ip, "ip cannot be null");
    Objects.requireNonNull(session, "session cannot be null");
    Objects.requireNonNull(bruteForce, "bruteForce cannot be null");
    Objects.requireNonNull(registration, "registration cannot be null");
    Objects.requireNonNull(audit, "audit cannot be null");
    Objects.requireNonNull(antiBot, "antiBot cannot be null");
    Objects.requireNonNull(bedrock, "bedrock cannot be null");
  }

  public SyAuthConfig(
      int configVersion,
      String language,
      AuthConfig auth,
      HashingConfig hashing,
      StorageConfig storage,
      PrivacyConfig privacy,
      IpConfig ip,
      SessionConfig session,
      BruteForceConfig bruteForce,
      RegistrationConfig registration,
      AuditConfig audit,
      AntiBotConfig antiBot) {
    this(
        configVersion,
        language,
        auth,
        hashing,
        storage,
        privacy,
        ip,
        session,
        bruteForce,
        registration,
        audit,
        antiBot,
        defaultBedrock());
  }

  public SyAuthConfig(
      int configVersion,
      String language,
      AuthConfig auth,
      HashingConfig hashing,
      StorageConfig storage,
      PrivacyConfig privacy,
      IpConfig ip,
      SessionConfig session,
      BruteForceConfig bruteForce,
      RegistrationConfig registration,
      AuditConfig audit) {
    this(
        configVersion,
        language,
        auth,
        hashing,
        storage,
        privacy,
        ip,
        session,
        bruteForce,
        registration,
        audit,
        defaultAntiBot());
  }

  public SyAuthConfig(
      int configVersion,
      String language,
      AuthConfig auth,
      HashingConfig hashing,
      StorageConfig storage,
      PrivacyConfig privacy,
      IpConfig ip,
      SessionConfig session,
      BruteForceConfig bruteForce,
      RegistrationConfig registration) {
    this(
        configVersion,
        language,
        auth,
        hashing,
        storage,
        privacy,
        ip,
        session,
        bruteForce,
        registration,
        new AuditConfig(true, 90));
  }

  public SyAuthConfig(
      int configVersion,
      String language,
      AuthConfig auth,
      HashingConfig hashing,
      StorageConfig storage,
      PrivacyConfig privacy,
      IpConfig ip,
      SessionConfig session,
      BruteForceConfig bruteForce) {
    this(
        configVersion,
        language,
        auth,
        hashing,
        storage,
        privacy,
        ip,
        session,
        bruteForce,
        new RegistrationConfig(3));
  }

  public SyAuthConfig(
      int configVersion,
      String language,
      AuthConfig auth,
      HashingConfig hashing,
      StorageConfig storage,
      PrivacyConfig privacy,
      IpConfig ip,
      SessionConfig session) {
    this(
        configVersion,
        language,
        auth,
        hashing,
        storage,
        privacy,
        ip,
        session,
        new BruteForceConfig(
            true,
            600,
            2,
            3600,
            new ThrottleScopeConfig(5, 60),
            new ThrottleScopeConfig(15, 120),
            new ThrottleScopeConfig(30, 60)),
        new RegistrationConfig(3));
  }

  public record AuthConfig(
      int loginTimeoutSeconds,
      int reminderIntervalSeconds,
      int maxFailedAttempts,
      boolean requirePasswordConfirmation,
      String namePattern,
      Pattern compiledNamePattern,
      PasswordConfig password,
      List<String> extraAllowedCommands) {

    public AuthConfig {
      Objects.requireNonNull(namePattern, "namePattern cannot be null");
      Objects.requireNonNull(compiledNamePattern, "compiledNamePattern cannot be null");
      Objects.requireNonNull(password, "password cannot be null");
      Objects.requireNonNull(extraAllowedCommands, "extraAllowedCommands cannot be null");
      extraAllowedCommands = Collections.unmodifiableList(extraAllowedCommands);
    }
  }

  public record PasswordConfig(
      int minLength, int maxLength, boolean blacklist, boolean rejectNameSubstring) {
    public PasswordConfig(int minLength, int maxLength) {
      this(minLength, maxLength, true, true);
    }
  }

  public record HashingConfig(
      int memoryKib, int iterations, int parallelism, int threads, int queueSize) {}

  public record StorageConfig(String type, String sqliteFile) {
    public StorageConfig {
      Objects.requireNonNull(type, "type cannot be null");
      Objects.requireNonNull(sqliteFile, "sqliteFile cannot be null");
    }
  }

  public record PrivacyConfig(boolean storeIp) {}

  public record IpConfig(boolean treatLoopbackAsUnusable, List<String> exemptAddresses) {
    public IpConfig {
      Objects.requireNonNull(exemptAddresses, "exemptAddresses cannot be null");
      exemptAddresses = Collections.unmodifiableList(exemptAddresses);
    }
  }

  public record SessionConfig(boolean enabled, int timeoutMinutes) {}

  public record BruteForceConfig(
      boolean enabled,
      int windowSeconds,
      int backoffMultiplier,
      int maxLockSeconds,
      ThrottleScopeConfig nameIp,
      ThrottleScopeConfig ip,
      ThrottleScopeConfig name) {
    public BruteForceConfig {
      Objects.requireNonNull(nameIp, "nameIp cannot be null");
      Objects.requireNonNull(ip, "ip cannot be null");
      Objects.requireNonNull(name, "name cannot be null");
    }

    public com.syauth.core.auth.LoginThrottle.Rules toRules() {
      return new com.syauth.core.auth.LoginThrottle.Rules(
          enabled,
          windowSeconds,
          backoffMultiplier,
          maxLockSeconds,
          new com.syauth.core.auth.LoginThrottle.ScopeRule(
              nameIp.maxFailures(), nameIp.baseLockSeconds()),
          new com.syauth.core.auth.LoginThrottle.ScopeRule(ip.maxFailures(), ip.baseLockSeconds()),
          new com.syauth.core.auth.LoginThrottle.ScopeRule(
              name.maxFailures(), name.baseLockSeconds()));
    }
  }

  public record ThrottleScopeConfig(int maxFailures, int baseLockSeconds) {}

  public record RegistrationConfig(int maxAccountsPerIp) {}

  public record AuditConfig(boolean enabled, int retentionDays) {}

  public record AntiBotConfig(
      boolean enabled,
      String mode,
      String preset,
      int challengeThreshold,
      int denyThreshold,
      List<String> allowlistNames,
      ListsConfig lists,
      JoinRateConfig joinRate,
      NamesConfig names,
      ClientConfig client,
      ChallengeConfig challenge,
      AttackModeConfig attackMode,
      java.util.Map<String, Integer> weights) {

    public AntiBotConfig {
      Objects.requireNonNull(mode, "mode cannot be null");
      Objects.requireNonNull(preset, "preset cannot be null");
      Objects.requireNonNull(allowlistNames, "allowlistNames cannot be null");
      Objects.requireNonNull(lists, "lists cannot be null");
      Objects.requireNonNull(joinRate, "joinRate cannot be null");
      Objects.requireNonNull(names, "names cannot be null");
      Objects.requireNonNull(client, "client cannot be null");
      Objects.requireNonNull(challenge, "challenge cannot be null");
      Objects.requireNonNull(attackMode, "attackMode cannot be null");
      Objects.requireNonNull(weights, "weights cannot be null");
      allowlistNames = Collections.unmodifiableList(allowlistNames);
      weights = Collections.unmodifiableMap(weights);
    }
  }

  public record ListsConfig(String allowlistFile, String greylistFile, String blocklistFile) {
    public ListsConfig {
      Objects.requireNonNull(allowlistFile, "allowlistFile cannot be null");
      Objects.requireNonNull(greylistFile, "greylistFile cannot be null");
      Objects.requireNonNull(blocklistFile, "blocklistFile cannot be null");
    }
  }

  public record JoinRateConfig(int windowSeconds) {}

  public record NamesConfig(
      List<String> suspiciousPatterns,
      List<Pattern> compiledSuspiciousPatterns,
      boolean seriesDetection,
      int seriesWindowSeconds) {
    public NamesConfig {
      Objects.requireNonNull(suspiciousPatterns, "suspiciousPatterns cannot be null");
      Objects.requireNonNull(
          compiledSuspiciousPatterns, "compiledSuspiciousPatterns cannot be null");
      suspiciousPatterns = Collections.unmodifiableList(suspiciousPatterns);
      compiledSuspiciousPatterns = Collections.unmodifiableList(compiledSuspiciousPatterns);
    }
  }

  public record ClientConfig(int brandCheckDelaySeconds, List<String> blockedBrands) {
    public ClientConfig {
      Objects.requireNonNull(blockedBrands, "blockedBrands cannot be null");
      blockedBrands = Collections.unmodifiableList(blockedBrands);
    }
  }

  public record ChallengeConfig(int codeLength, int ttlSeconds, int maxAttempts) {}

  public record AttackModeConfig(boolean enabled, int triggerJoinsPer10s, int cooldownSeconds) {}

  public static AntiBotConfig defaultAntiBot() {
    return new AntiBotConfig(
        true,
        "enforce",
        "strict",
        0,
        0,
        Collections.emptyList(),
        new ListsConfig(
            "anti-bot/allowlist.txt", "anti-bot/greylist.txt", "anti-bot/blocklist.txt"),
        new JoinRateConfig(60),
        new NamesConfig(Collections.emptyList(), Collections.emptyList(), true, 600),
        new ClientConfig(3, Collections.emptyList()),
        new ChallengeConfig(5, 30, 3),
        new AttackModeConfig(true, 0, 120),
        Collections.emptyMap());
  }

  /**
   * Built-in Bedrock (Floodgate) authentication settings.
   *
   * @param enabled master switch for Bedrock auto-authentication
   * @param autoRegister automatically register verified Bedrock players that have no account
   * @param autoLogin automatically authenticate existing Bedrock accounts on join
   * @param requireFloodgate must remain true; Bedrock identity requires Floodgate verification
   * @param identity identity and collision-handling settings
   * @param security generated-credential settings
   * @param behavior dialog-bypass settings
   */
  public record BedrockConfig(
      boolean enabled,
      boolean autoRegister,
      boolean autoLogin,
      boolean requireFloodgate,
      IdentityConfig identity,
      SecurityConfig security,
      BehaviorConfig behavior) {

    public BedrockConfig {
      Objects.requireNonNull(identity, "identity cannot be null");
      Objects.requireNonNull(security, "security cannot be null");
      Objects.requireNonNull(behavior, "behavior cannot be null");
    }
  }

  /**
   * Bedrock identity handling.
   *
   * @param useFloodgateUuid must remain true; the Floodgate UUID is the Bedrock identity
   * @param preventNameCollision disconnect Bedrock players whose username is owned by another
   *     account instead of letting them into the password flow
   */
  public record IdentityConfig(boolean useFloodgateUuid, boolean preventNameCollision) {}

  /**
   * Security settings for automatically generated Bedrock credentials.
   *
   * @param generateRandomPassword must remain true; auto-registration needs internal credentials
   * @param neverLogGeneratedPassword must remain true; generated passwords must never be logged
   * @param passwordLength length of generated passwords (16 to 64)
   */
  public record SecurityConfig(
      boolean generateRandomPassword, boolean neverLogGeneratedPassword, int passwordLength) {}

  /**
   * Bedrock dialog behavior.
   *
   * @param bypassPasswordLogin skip the password flow for verified Bedrock players and run
   *     auto-registration/auto-login instead
   * @param bypassLoginDialog skip anti-bot captcha challenges for verified Bedrock players
   */
  public record BehaviorConfig(boolean bypassPasswordLogin, boolean bypassLoginDialog) {}

  /** Default Bedrock configuration used when the section is absent. */
  public static BedrockConfig defaultBedrock() {
    return new BedrockConfig(
        true,
        true,
        true,
        true,
        new IdentityConfig(true, true),
        new SecurityConfig(true, true, 32),
        new BehaviorConfig(true, true));
  }
}
