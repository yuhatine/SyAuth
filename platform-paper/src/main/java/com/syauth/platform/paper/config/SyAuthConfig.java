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
    BedrockConfig bedrock,
    DialogConfig dialog,
    NetworkConfig network) {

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
    Objects.requireNonNull(dialog, "dialog cannot be null");
    Objects.requireNonNull(network, "network cannot be null");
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
        defaultBedrock(),
        defaultDialog(),
        defaultNetwork());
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

  public record StorageConfig(String type, String sqliteFile, MysqlConfig mysql) {
    public StorageConfig {
      Objects.requireNonNull(type, "type cannot be null");
      Objects.requireNonNull(sqliteFile, "sqliteFile cannot be null");
    }

    /** Compatibility constructor for SQLite-only configurations. */
    public StorageConfig(String type, String sqliteFile) {
      this(type, sqliteFile, defaultMysql());
    }

    /** Returns whether MySQL/MariaDB is the selected backend. */
    public boolean isMysql() {
      return "mysql".equalsIgnoreCase(type);
    }

    /** Returns whether SQLite is the selected backend. */
    public boolean isSqlite() {
      return !isMysql();
    }

    /**
     * Builds the MySQL database configuration for the configured mysql section, independent of the
     * selected backend type (used by the migration command).
     *
     * @return MySQL database configuration
     */
    public com.syauth.core.storage.DatabaseConfig toMysqlDatabaseConfig() {
      return com.syauth.core.storage.DatabaseConfig.mysql(
          new com.syauth.core.storage.MysqlSettings(
              mysql.host(),
              mysql.port(),
              mysql.database(),
              mysql.username(),
              mysql.password(),
              mysql.parameters(),
              new com.syauth.core.storage.PoolSettings(
                  mysql.pool().maximumPoolSize(),
                  mysql.pool().minimumIdle(),
                  mysql.pool().connectionTimeout(),
                  mysql.pool().idleTimeout(),
                  mysql.pool().maxLifetime())));
    }

    /**
     * Resolves the platform-neutral database configuration.
     *
     * @param dataFolder plugin data folder
     * @return database configuration for the storage factory
     */
    public com.syauth.core.storage.DatabaseConfig toDatabaseConfig(java.nio.file.Path dataFolder) {
      if (isMysql()) {
        return com.syauth.core.storage.DatabaseConfig.mysql(
            new com.syauth.core.storage.MysqlSettings(
                mysql.host(),
                mysql.port(),
                mysql.database(),
                mysql.username(),
                mysql.password(),
                mysql.parameters(),
                new com.syauth.core.storage.PoolSettings(
                    mysql.pool().maximumPoolSize(),
                    mysql.pool().minimumIdle(),
                    mysql.pool().connectionTimeout(),
                    mysql.pool().idleTimeout(),
                    mysql.pool().maxLifetime())));
      }
      return com.syauth.core.storage.DatabaseConfig.sqlite(dataFolder.resolve(sqliteFile));
    }

    /** Default MySQL settings used when the mysql section is absent. */
    public static MysqlConfig defaultMysql() {
      return new MysqlConfig(
          "localhost",
          3306,
          "syauth",
          "syauth",
          "",
          "useSSL=false&serverTimezone=UTC",
          new PoolConfig(10, 2, 5_000L, 600_000L, 1_800_000L));
    }
  }

  public record MysqlConfig(
      String host,
      int port,
      String database,
      String username,
      String password,
      String parameters,
      PoolConfig pool) {
    public MysqlConfig {
      Objects.requireNonNull(host, "host cannot be null");
      Objects.requireNonNull(database, "database cannot be null");
      Objects.requireNonNull(username, "username cannot be null");
      Objects.requireNonNull(pool, "pool cannot be null");
    }
  }

  public record PoolConfig(
      int maximumPoolSize,
      int minimumIdle,
      long connectionTimeout,
      long idleTimeout,
      long maxLifetime) {}

  public record PrivacyConfig(boolean storeIp) {}

  public record IpConfig(boolean treatLoopbackAsUnusable, List<String> exemptAddresses) {
    public IpConfig {
      Objects.requireNonNull(exemptAddresses, "exemptAddresses cannot be null");
      exemptAddresses = Collections.unmodifiableList(exemptAddresses);
    }
  }

  public record SessionConfig(
      boolean enabled,
      int timeoutMinutes,
      boolean shareAcrossServers,
      int expirationMinutes,
      boolean refreshOnActivity,
      boolean invalidateOnLogout,
      boolean invalidateOnPasswordChange,
      boolean invalidateOnIpChange,
      SessionSecurity security) {

    public SessionConfig {
      Objects.requireNonNull(security, "security cannot be null");
    }

    /** Compatibility constructor preserving the pre-Stage-3 IP-session configuration. */
    public SessionConfig(boolean enabled, int timeoutMinutes) {
      this(
          enabled,
          timeoutMinutes,
          false,
          30,
          false,
          true,
          true,
          false,
          new SessionSecurity(true, true, true, true));
    }

    /** Returns whether persistent cross-server sessions are active. */
    public boolean networkSessions() {
      return enabled && shareAcrossServers;
    }
  }

  public record SessionSecurity(
      boolean bindToUuid,
      boolean useSecureSessionTokens,
      boolean neverStorePlaintextTokens,
      boolean preventSessionReplay) {}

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

  /**
   * Interactive authentication dialog settings.
   *
   * @param enabled master switch for native dialogs where supported
   * @param autoOpen automatically open the login dialog for unauthenticated players on join
   * @param reopenOnFailure reopen the dialog after a failed authentication attempt
   * @param showSessionInformation show session expiry in the status dialog
   * @param login login dialog presentation
   * @param register registration dialog presentation
   * @param behavior dialog behavior flags
   */
  public record DialogConfig(
      boolean enabled,
      boolean autoOpen,
      boolean reopenOnFailure,
      boolean showSessionInformation,
      LoginDialogConfig login,
      RegisterDialogConfig register,
      DialogBehaviorConfig behavior) {
    public DialogConfig {
      Objects.requireNonNull(login, "login cannot be null");
      Objects.requireNonNull(register, "register cannot be null");
      Objects.requireNonNull(behavior, "behavior cannot be null");
    }
  }

  public record LoginDialogConfig(boolean enabled, String title, String description) {
    public LoginDialogConfig {
      Objects.requireNonNull(title, "title cannot be null");
      Objects.requireNonNull(description, "description cannot be null");
    }
  }

  public record RegisterDialogConfig(boolean enabled, String title, String description) {
    public RegisterDialogConfig {
      Objects.requireNonNull(title, "title cannot be null");
      Objects.requireNonNull(description, "description cannot be null");
    }
  }

  /**
   * Dialog behavior flags.
   *
   * @param allowCommandFallback keep chat prompts and command auth available alongside dialogs
   * @param closeAfterSuccess close the dialog after successful authentication
   * @param preventUnauthenticatedInteraction restrict unauthenticated players to the auth dialog
   */
  public record DialogBehaviorConfig(
      boolean allowCommandFallback,
      boolean closeAfterSuccess,
      boolean preventUnauthenticatedInteraction) {}

  /** Proxy/network integration settings. */
  public record NetworkConfig(String sharedSecret) {
    public NetworkConfig {
      Objects.requireNonNull(sharedSecret, "sharedSecret cannot be null");
    }
  }

  /** Default dialog configuration used when the section is absent. */
  public static DialogConfig defaultDialog() {
    return new DialogConfig(
        true,
        true,
        true,
        true,
        new LoginDialogConfig(true, "SyAuth Login", "Enter your password to access the server."),
        new RegisterDialogConfig(true, "SyAuth Registration", "Create your account to continue."),
        new DialogBehaviorConfig(true, true, true));
  }

  /** Default network configuration used when the section is absent. */
  public static NetworkConfig defaultNetwork() {
    return new NetworkConfig("");
  }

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
