package com.syauth.platform.paper.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

public final class ConfigLoader {

  public static final int BUNDLED_CONFIG_VERSION = 5;
  public static final String DEFAULT_LANGUAGE = "en";

  public static final Set<String> KNOWN_SIGNAL_CODES =
      Set.of(
          "ip-rate-1",
          "ip-rate-2",
          "ip-rate-3",
          "greylist",
          "name-pattern",
          "name-series",
          "name-digit-heavy",
          "unknown-account",
          "trusted-return",
          "challenge-failures",
          "attack-mode",
          "brand-missing",
          "brand-blocked",
          "locale-missing");

  private static final int DEFAULT_LOGIN_TIMEOUT_SECONDS = 60;
  private static final int DEFAULT_REMINDER_INTERVAL_SECONDS = 10;
  private static final int DEFAULT_MAX_FAILED_ATTEMPTS = 5;
  private static final boolean DEFAULT_REQUIRE_PASSWORD_CONFIRMATION = true;
  private static final String DEFAULT_NAME_PATTERN = "^[A-Za-z0-9_]{3,16}$";
  private static final int DEFAULT_PASSWORD_MIN_LENGTH = 8;
  private static final int DEFAULT_PASSWORD_MAX_LENGTH = 64;
  private static final boolean DEFAULT_PASSWORD_BLACKLIST = true;
  private static final boolean DEFAULT_PASSWORD_REJECT_NAME_SUBSTRING = true;

  private static final int DEFAULT_HASHING_MEMORY_KIB = 19456;
  private static final int DEFAULT_HASHING_ITERATIONS = 2;
  private static final int DEFAULT_HASHING_PARALLELISM = 1;
  private static final int DEFAULT_HASHING_THREADS = 0;
  private static final int DEFAULT_HASHING_QUEUE_SIZE = 32;

  private static final String DEFAULT_STORAGE_TYPE = "sqlite";
  private static final String DEFAULT_STORAGE_SQLITE_FILE = "accounts.db";
  private static final boolean DEFAULT_PRIVACY_STORE_IP = true;

  private static final boolean DEFAULT_IP_TREAT_LOOPBACK_AS_UNUSABLE = true;
  private static final boolean DEFAULT_SESSION_ENABLED = false;
  private static final int DEFAULT_SESSION_TIMEOUT_MINUTES = 10;

  private static final boolean DEFAULT_BRUTE_FORCE_ENABLED = true;
  private static final int DEFAULT_BRUTE_FORCE_WINDOW_SECONDS = 600;
  private static final int DEFAULT_BRUTE_FORCE_BACKOFF_MULTIPLIER = 2;
  private static final int DEFAULT_BRUTE_FORCE_MAX_LOCK_SECONDS = 3600;
  private static final int DEFAULT_BRUTE_FORCE_NAME_IP_MAX_FAILURES = 5;
  private static final int DEFAULT_BRUTE_FORCE_NAME_IP_BASE_LOCK_SECONDS = 60;
  private static final int DEFAULT_BRUTE_FORCE_IP_MAX_FAILURES = 15;
  private static final int DEFAULT_BRUTE_FORCE_IP_BASE_LOCK_SECONDS = 120;
  private static final int DEFAULT_BRUTE_FORCE_NAME_MAX_FAILURES = 30;
  private static final int DEFAULT_BRUTE_FORCE_NAME_BASE_LOCK_SECONDS = 60;

  private static final int DEFAULT_REGISTRATION_MAX_ACCOUNTS_PER_IP = 3;

  private static final String DEFAULT_STORAGE_MYSQL_HOST = "localhost";
  private static final int DEFAULT_STORAGE_MYSQL_PORT = 3306;
  private static final String DEFAULT_STORAGE_MYSQL_DATABASE = "syauth";
  private static final String DEFAULT_STORAGE_MYSQL_USERNAME = "syauth";
  private static final String DEFAULT_STORAGE_MYSQL_PASSWORD = "";
  private static final String DEFAULT_STORAGE_MYSQL_PARAMETERS = "useSSL=false&serverTimezone=UTC";
  private static final int DEFAULT_STORAGE_MYSQL_POOL_MAX = 10;
  private static final int DEFAULT_STORAGE_MYSQL_POOL_MIN_IDLE = 2;
  private static final long DEFAULT_STORAGE_MYSQL_CONN_TIMEOUT = 5_000L;
  private static final long DEFAULT_STORAGE_MYSQL_IDLE_TIMEOUT = 600_000L;
  private static final long DEFAULT_STORAGE_MYSQL_MAX_LIFETIME = 1_800_000L;

  private static final boolean DEFAULT_SESSION_SHARE_ACROSS_SERVERS = false;
  private static final int DEFAULT_SESSION_EXPIRATION_MINUTES = 30;
  private static final boolean DEFAULT_SESSION_REFRESH_ON_ACTIVITY = false;
  private static final boolean DEFAULT_SESSION_INVALIDATE_ON_LOGOUT = true;
  private static final boolean DEFAULT_SESSION_INVALIDATE_ON_PASSWORD_CHANGE = true;
  private static final boolean DEFAULT_SESSION_INVALIDATE_ON_IP_CHANGE = false;

  private static final boolean DEFAULT_DIALOG_ENABLED = true;
  private static final boolean DEFAULT_DIALOG_AUTO_OPEN = true;
  private static final boolean DEFAULT_DIALOG_REOPEN_ON_FAILURE = true;
  private static final boolean DEFAULT_DIALOG_SHOW_SESSION_INFO = true;
  private static final String DEFAULT_DIALOG_LOGIN_TITLE = "SyAuth Login";
  private static final String DEFAULT_DIALOG_LOGIN_DESCRIPTION =
      "Enter your password to access the server.";
  private static final String DEFAULT_DIALOG_REGISTER_TITLE = "SyAuth Registration";
  private static final String DEFAULT_DIALOG_REGISTER_DESCRIPTION =
      "Create your account to continue.";
  private static final boolean DEFAULT_DIALOG_ALLOW_COMMAND_FALLBACK = true;
  private static final boolean DEFAULT_DIALOG_CLOSE_AFTER_SUCCESS = true;
  private static final boolean DEFAULT_DIALOG_PREVENT_UNAUTH_INTERACTION = true;

  private static final boolean DEFAULT_AUDIT_ENABLED = true;
  private static final int DEFAULT_AUDIT_RETENTION_DAYS = 90;

  private ConfigLoader() {}

  public static ConfigLoadResult load(FileConfiguration config) {
    return load(config, lang -> "en".equalsIgnoreCase(lang) || "id".equalsIgnoreCase(lang));
  }

  public static ConfigLoadResult load(FileConfiguration config, Predicate<String> languageExists) {
    Objects.requireNonNull(config, "config cannot be null");
    Objects.requireNonNull(languageExists, "languageExists cannot be null");

    List<String> errors = new ArrayList<>();
    List<String> warnings = new ArrayList<>();

    int configVersion = config.getInt("config-version", BUNDLED_CONFIG_VERSION);
    if (config.contains("config-version") && configVersion < BUNDLED_CONFIG_VERSION) {
      warnings.add(
          "config-version: version "
              + configVersion
              + " is older than bundled version "
              + BUNDLED_CONFIG_VERSION
              + ", new options may be missing");
    }

    String configuredLanguage = config.getString("language", DEFAULT_LANGUAGE);
    String language = DEFAULT_LANGUAGE;
    if (configuredLanguage == null || configuredLanguage.isBlank()) {
      warnings.add("language: not specified or blank, using default 'en'");
    } else if (!languageExists.test(configuredLanguage.trim())) {
      warnings.add(
          "language: language file for '"
              + configuredLanguage.trim()
              + "' not found, falling back to 'en'");
    } else {
      language = configuredLanguage.trim().toLowerCase(Locale.ROOT);
    }

    int loginTimeoutSeconds =
        config.getInt("auth.login-timeout-seconds", DEFAULT_LOGIN_TIMEOUT_SECONDS);
    if (loginTimeoutSeconds < 10 || loginTimeoutSeconds > 600) {
      errors.add("auth.login-timeout-seconds: value must be between 10 and 600 seconds");
    }

    int reminderIntervalSeconds =
        config.getInt("auth.reminder-interval-seconds", DEFAULT_REMINDER_INTERVAL_SECONDS);
    if (reminderIntervalSeconds < 2 || reminderIntervalSeconds > 60) {
      errors.add("auth.reminder-interval-seconds: value must be between 2 and 60 seconds");
    } else if (reminderIntervalSeconds >= loginTimeoutSeconds) {
      errors.add(
          "auth.reminder-interval-seconds: value must be smaller than auth.login-timeout-seconds");
    }

    int maxFailedAttempts = config.getInt("auth.max-failed-attempts", DEFAULT_MAX_FAILED_ATTEMPTS);
    if (maxFailedAttempts < 1 || maxFailedAttempts > 20) {
      errors.add("auth.max-failed-attempts: value must be between 1 and 20");
    }

    boolean requirePasswordConfirmation =
        config.getBoolean(
            "auth.require-password-confirmation", DEFAULT_REQUIRE_PASSWORD_CONFIRMATION);

    String namePattern = config.getString("auth.name-pattern", DEFAULT_NAME_PATTERN);
    Pattern compiledNamePattern = null;
    if (namePattern == null || namePattern.isBlank()) {
      errors.add("auth.name-pattern: pattern cannot be empty");
    } else {
      try {
        compiledNamePattern = Pattern.compile(namePattern);
      } catch (PatternSyntaxException e) {
        errors.add("auth.name-pattern: invalid regular expression (" + e.getMessage() + ")");
      }
    }

    int minLength = config.getInt("auth.password.min-length", DEFAULT_PASSWORD_MIN_LENGTH);
    if (minLength < 6 || minLength > 64) {
      errors.add("auth.password.min-length: value must be between 6 and 64");
    }

    int maxLength = config.getInt("auth.password.max-length", DEFAULT_PASSWORD_MAX_LENGTH);
    if (maxLength < minLength || maxLength > 128) {
      errors.add(
          "auth.password.max-length: value must be at least min-length ("
              + minLength
              + ") and at most 128");
    }

    boolean passwordBlacklist =
        config.getBoolean("auth.password.blacklist", DEFAULT_PASSWORD_BLACKLIST);
    boolean passwordRejectNameSubstring =
        config.getBoolean(
            "auth.password.reject-name-substring", DEFAULT_PASSWORD_REJECT_NAME_SUBSTRING);

    List<String> rawCommands = config.getStringList("auth.extra-allowed-commands");
    List<String> extraAllowedCommands = new ArrayList<>();
    if (rawCommands != null) {
      for (String command : rawCommands) {
        if (command == null || command.isBlank()) {
          continue;
        }
        String normalized = command.trim().toLowerCase(Locale.ROOT);
        while (normalized.startsWith("/")) {
          normalized = normalized.substring(1);
        }
        if (!normalized.isEmpty()) {
          extraAllowedCommands.add(normalized);
        }
      }
    }

    int memoryKib = config.getInt("hashing.memory-kib", DEFAULT_HASHING_MEMORY_KIB);
    if (memoryKib < 8192) {
      errors.add("hashing.memory-kib: value must be at least 8192 KiB");
    }

    int iterations = config.getInt("hashing.iterations", DEFAULT_HASHING_ITERATIONS);
    if (iterations < 1) {
      errors.add("hashing.iterations: value must be at least 1");
    }

    int parallelism = config.getInt("hashing.parallelism", DEFAULT_HASHING_PARALLELISM);
    if (parallelism < 1 || parallelism > 16) {
      errors.add("hashing.parallelism: value must be between 1 and 16");
    }

    int threads = config.getInt("hashing.threads", DEFAULT_HASHING_THREADS);
    if (threads < 0 || threads > 16) {
      errors.add("hashing.threads: value must be between 0 and 16");
    }

    int queueSize = config.getInt("hashing.queue-size", DEFAULT_HASHING_QUEUE_SIZE);
    if (queueSize < 1 || queueSize > 1024) {
      errors.add("hashing.queue-size: value must be between 1 and 1024");
    }

    String storageType = config.getString("storage.type", DEFAULT_STORAGE_TYPE);
    boolean mysqlSelected = storageType != null && storageType.trim().equalsIgnoreCase("mysql");
    if (storageType == null || (!storageType.trim().equalsIgnoreCase("sqlite") && !mysqlSelected)) {
      errors.add("storage.type: storage type must be 'sqlite' or 'mysql'");
    } else {
      storageType = mysqlSelected ? "mysql" : "sqlite";
    }

    String sqliteFile = config.getString("storage.sqlite-file", DEFAULT_STORAGE_SQLITE_FILE);
    if (sqliteFile == null || sqliteFile.isBlank()) {
      errors.add("storage.sqlite-file: filename cannot be empty");
    } else {
      sqliteFile = sqliteFile.trim();
      if (sqliteFile.contains("/") || sqliteFile.contains("\\") || sqliteFile.contains("..")) {
        errors.add(
            "storage.sqlite-file: filename must not contain path separators or directory traversal ('..')");
      }
    }

    String mysqlHost = DEFAULT_STORAGE_MYSQL_HOST;
    int mysqlPort = DEFAULT_STORAGE_MYSQL_PORT;
    String mysqlDatabase = DEFAULT_STORAGE_MYSQL_DATABASE;
    String mysqlUsername = DEFAULT_STORAGE_MYSQL_USERNAME;
    String mysqlPassword = DEFAULT_STORAGE_MYSQL_PASSWORD;
    String mysqlParameters = DEFAULT_STORAGE_MYSQL_PARAMETERS;
    int mysqlPoolMax = DEFAULT_STORAGE_MYSQL_POOL_MAX;
    int mysqlPoolMinIdle = DEFAULT_STORAGE_MYSQL_POOL_MIN_IDLE;
    long mysqlConnTimeout = DEFAULT_STORAGE_MYSQL_CONN_TIMEOUT;
    long mysqlIdleTimeout = DEFAULT_STORAGE_MYSQL_IDLE_TIMEOUT;
    long mysqlMaxLifetime = DEFAULT_STORAGE_MYSQL_MAX_LIFETIME;
    if (mysqlSelected) {
      mysqlHost = config.getString("storage.mysql.host", DEFAULT_STORAGE_MYSQL_HOST);
      if (mysqlHost == null || mysqlHost.isBlank()) {
        errors.add("storage.mysql.host: hostname must not be blank");
        mysqlHost = DEFAULT_STORAGE_MYSQL_HOST;
      } else {
        mysqlHost = mysqlHost.trim();
      }
      mysqlPort = config.getInt("storage.mysql.port", DEFAULT_STORAGE_MYSQL_PORT);
      if (mysqlPort < 1 || mysqlPort > 65535) {
        errors.add("storage.mysql.port: port must be between 1 and 65535");
      }
      mysqlDatabase = config.getString("storage.mysql.database", DEFAULT_STORAGE_MYSQL_DATABASE);
      if (mysqlDatabase == null || mysqlDatabase.isBlank() || mysqlDatabase.contains("/")) {
        errors.add("storage.mysql.database: database name must be non-blank and contain no '/'");
        mysqlDatabase = DEFAULT_STORAGE_MYSQL_DATABASE;
      } else {
        mysqlDatabase = mysqlDatabase.trim();
      }
      mysqlUsername = config.getString("storage.mysql.username", DEFAULT_STORAGE_MYSQL_USERNAME);
      if (mysqlUsername == null || mysqlUsername.isBlank()) {
        errors.add("storage.mysql.username: username must not be blank");
        mysqlUsername = DEFAULT_STORAGE_MYSQL_USERNAME;
      } else {
        mysqlUsername = mysqlUsername.trim();
      }
      mysqlPassword = config.getString("storage.mysql.password", DEFAULT_STORAGE_MYSQL_PASSWORD);
      if (mysqlPassword == null) {
        mysqlPassword = "";
      }
      mysqlParameters =
          config.getString("storage.mysql.parameters", DEFAULT_STORAGE_MYSQL_PARAMETERS);
      if (mysqlParameters == null) {
        mysqlParameters = "";
      }
      mysqlParameters = mysqlParameters.trim();
      if (mysqlParameters.contains("jdbc:")) {
        errors.add(
            "storage.mysql.parameters: must be a JDBC parameter list without 'jdbc:' prefix");
      }

      mysqlPoolMax =
          config.getInt("storage.mysql.pool.maximum-pool-size", DEFAULT_STORAGE_MYSQL_POOL_MAX);
      if (mysqlPoolMax < 1 || mysqlPoolMax > 64) {
        errors.add("storage.mysql.pool.maximum-pool-size: value must be between 1 and 64");
      }
      mysqlPoolMinIdle =
          config.getInt("storage.mysql.pool.minimum-idle", DEFAULT_STORAGE_MYSQL_POOL_MIN_IDLE);
      if (mysqlPoolMinIdle < 0 || mysqlPoolMinIdle > mysqlPoolMax) {
        errors.add(
            "storage.mysql.pool.minimum-idle: value must be between 0 and maximum-pool-size");
      }
      mysqlConnTimeout =
          config.getLong(
              "storage.mysql.pool.connection-timeout", DEFAULT_STORAGE_MYSQL_CONN_TIMEOUT);
      if (mysqlConnTimeout < 250 || mysqlConnTimeout > 120_000L) {
        errors.add(
            "storage.mysql.pool.connection-timeout: value must be between 250 and 120000 ms");
      }
      mysqlIdleTimeout =
          config.getLong("storage.mysql.pool.idle-timeout", DEFAULT_STORAGE_MYSQL_IDLE_TIMEOUT);
      if (mysqlIdleTimeout < 10_000 || mysqlIdleTimeout > 3_600_000L) {
        errors.add("storage.mysql.pool.idle-timeout: value must be between 10000 and 3600000 ms");
      }
      mysqlMaxLifetime =
          config.getLong("storage.mysql.pool.max-lifetime", DEFAULT_STORAGE_MYSQL_MAX_LIFETIME);
      if (mysqlMaxLifetime < 30_000 || mysqlMaxLifetime > 7_200_000L) {
        errors.add("storage.mysql.pool.max-lifetime: value must be between 30000 and 7200000 ms");
      }
    }

    boolean storeIp = config.getBoolean("privacy.store-ip", DEFAULT_PRIVACY_STORE_IP);

    boolean treatLoopbackAsUnusable =
        config.getBoolean("ip.treat-loopback-as-unusable", DEFAULT_IP_TREAT_LOOPBACK_AS_UNUSABLE);
    List<String> rawExempt = config.getStringList("ip.exempt-addresses");
    List<String> exemptAddresses = new ArrayList<>();
    if (rawExempt != null) {
      for (String addr : rawExempt) {
        if (addr != null && !addr.isBlank()) {
          exemptAddresses.add(addr.trim());
        }
      }
    }

    boolean sessionEnabled = config.getBoolean("session.enabled", DEFAULT_SESSION_ENABLED);
    int sessionTimeoutMinutes =
        config.getInt("session.timeout-minutes", DEFAULT_SESSION_TIMEOUT_MINUTES);
    if (sessionTimeoutMinutes < 1 || sessionTimeoutMinutes > 1440) {
      errors.add("session.timeout-minutes: value must be between 1 and 1440");
    }
    boolean shareAcrossServers =
        config.getBoolean("session.share-across-servers", DEFAULT_SESSION_SHARE_ACROSS_SERVERS);
    int sessionExpirationMinutes =
        config.getInt("session.expiration-minutes", DEFAULT_SESSION_EXPIRATION_MINUTES);
    if (sessionExpirationMinutes < 1 || sessionExpirationMinutes > 43_200) {
      errors.add("session.expiration-minutes: value must be between 1 and 43200 minutes");
    }
    boolean refreshOnActivity =
        config.getBoolean("session.refresh-on-activity", DEFAULT_SESSION_REFRESH_ON_ACTIVITY);
    boolean invalidateOnLogout =
        config.getBoolean("session.invalidate-on-logout", DEFAULT_SESSION_INVALIDATE_ON_LOGOUT);
    boolean invalidateOnPasswordChange =
        config.getBoolean(
            "session.invalidate-on-password-change", DEFAULT_SESSION_INVALIDATE_ON_PASSWORD_CHANGE);
    boolean invalidateOnIpChange =
        config.getBoolean(
            "session.invalidate-on-ip-change", DEFAULT_SESSION_INVALIDATE_ON_IP_CHANGE);
    boolean bindToUuid = config.getBoolean("session.security.bind-to-uuid", true);
    boolean useSecureTokens = config.getBoolean("session.security.use-secure-session-tokens", true);
    boolean neverStorePlaintextTokens =
        config.getBoolean("session.security.never-store-plaintext-tokens", true);
    boolean preventSessionReplay =
        config.getBoolean("session.security.prevent-session-replay", true);
    if (shareAcrossServers && !sessionEnabled) {
      errors.add("session.share-across-servers: requires session.enabled to be true");
    }
    if (shareAcrossServers) {
      if (!bindToUuid) {
        errors.add("session.security.bind-to-uuid: must be true for cross-server sessions");
      }
      if (!useSecureTokens) {
        errors.add(
            "session.security.use-secure-session-tokens: must be true for cross-server sessions");
      }
      if (!neverStorePlaintextTokens) {
        errors.add(
            "session.security.never-store-plaintext-tokens: must be true for cross-server sessions");
      }
      if (!preventSessionReplay) {
        errors.add(
            "session.security.prevent-session-replay: must be true for cross-server sessions");
      }
    }
    if (invalidateOnIpChange && !storeIp) {
      errors.add("session.invalidate-on-ip-change: requires privacy.store-ip to be true");
    }
    if (shareAcrossServers && !mysqlSelected) {
      warnings.add(
          "session.share-across-servers is enabled with SQLite; cross-server sessions require a"
              + " shared database, use MySQL for multi-server networks");
    }

    boolean bruteForceEnabled =
        config.getBoolean("brute-force.enabled", DEFAULT_BRUTE_FORCE_ENABLED);
    int windowSeconds =
        config.getInt("brute-force.window-seconds", DEFAULT_BRUTE_FORCE_WINDOW_SECONDS);
    if (windowSeconds < 10 || windowSeconds > 86400) {
      errors.add("brute-force.window-seconds: value must be between 10 and 86400 seconds");
    }

    int backoffMultiplier =
        config.getInt("brute-force.backoff-multiplier", DEFAULT_BRUTE_FORCE_BACKOFF_MULTIPLIER);
    if (backoffMultiplier < 1 || backoffMultiplier > 10) {
      errors.add("brute-force.backoff-multiplier: value must be between 1 and 10");
    }

    int maxLockSeconds =
        config.getInt("brute-force.max-lock-seconds", DEFAULT_BRUTE_FORCE_MAX_LOCK_SECONDS);
    if (maxLockSeconds < 10 || maxLockSeconds > 86400) {
      errors.add("brute-force.max-lock-seconds: value must be between 10 and 86400 seconds");
    }

    int nameIpMaxFailures =
        config.getInt("brute-force.name-ip.max-failures", DEFAULT_BRUTE_FORCE_NAME_IP_MAX_FAILURES);
    if (nameIpMaxFailures < 1 || nameIpMaxFailures > 100) {
      errors.add("brute-force.name-ip.max-failures: value must be between 1 and 100");
    }

    int nameIpBaseLockSeconds =
        config.getInt(
            "brute-force.name-ip.base-lock-seconds", DEFAULT_BRUTE_FORCE_NAME_IP_BASE_LOCK_SECONDS);
    if (nameIpBaseLockSeconds < 1 || nameIpBaseLockSeconds > 86400) {
      errors.add(
          "brute-force.name-ip.base-lock-seconds: value must be between 1 and 86400 seconds");
    }

    int ipMaxFailures =
        config.getInt("brute-force.ip.max-failures", DEFAULT_BRUTE_FORCE_IP_MAX_FAILURES);
    if (ipMaxFailures < 1 || ipMaxFailures > 500) {
      errors.add("brute-force.ip.max-failures: value must be between 1 and 500");
    }

    int ipBaseLockSeconds =
        config.getInt("brute-force.ip.base-lock-seconds", DEFAULT_BRUTE_FORCE_IP_BASE_LOCK_SECONDS);
    if (ipBaseLockSeconds < 1 || ipBaseLockSeconds > 86400) {
      errors.add("brute-force.ip.base-lock-seconds: value must be between 1 and 86400 seconds");
    }

    int nameMaxFailures =
        config.getInt("brute-force.name.max-failures", DEFAULT_BRUTE_FORCE_NAME_MAX_FAILURES);
    if (nameMaxFailures < 1 || nameMaxFailures > 500) {
      errors.add("brute-force.name.max-failures: value must be between 1 and 500");
    }

    int nameBaseLockSeconds =
        config.getInt(
            "brute-force.name.base-lock-seconds", DEFAULT_BRUTE_FORCE_NAME_BASE_LOCK_SECONDS);
    if (nameBaseLockSeconds < 1 || nameBaseLockSeconds > 86400) {
      errors.add("brute-force.name.base-lock-seconds: value must be between 1 and 86400 seconds");
    }

    int maxAccountsPerIp =
        config.getInt("registration.max-accounts-per-ip", DEFAULT_REGISTRATION_MAX_ACCOUNTS_PER_IP);
    if (maxAccountsPerIp < 0 || maxAccountsPerIp > 50) {
      errors.add("registration.max-accounts-per-ip: value must be between 0 and 50");
    }
    if (maxAccountsPerIp > 0 && !storeIp) {
      errors.add(
          "registration.max-accounts-per-ip cannot be greater than 0 when privacy.store-ip is false");
    }

    boolean auditEnabled = config.getBoolean("audit.enabled", DEFAULT_AUDIT_ENABLED);
    int auditRetentionDays = config.getInt("audit.retention-days", DEFAULT_AUDIT_RETENTION_DAYS);
    if (auditRetentionDays < 1 || auditRetentionDays > 3650) {
      errors.add("audit.retention-days: value must be between 1 and 3650 days");
    }

    // Anti-bot configuration parsing
    boolean antiBotEnabled = config.getBoolean("anti-bot.enabled", true);

    String antiBotModeRaw = config.getString("anti-bot.mode", "enforce");
    String antiBotMode = "enforce";
    if (antiBotModeRaw != null && !antiBotModeRaw.isBlank()) {
      String modeLower = antiBotModeRaw.trim().toLowerCase(Locale.ROOT);
      if ("observe".equals(modeLower) || "enforce".equals(modeLower)) {
        antiBotMode = modeLower;
      } else {
        errors.add("anti-bot.mode: value must be 'observe' or 'enforce'");
      }
    }

    String antiBotPresetRaw = config.getString("anti-bot.preset", "strict");
    String antiBotPreset = "strict";
    if (antiBotPresetRaw != null && !antiBotPresetRaw.isBlank()) {
      String presetLower = antiBotPresetRaw.trim().toLowerCase(Locale.ROOT);
      if ("light".equals(presetLower)
          || "strict".equals(presetLower)
          || "paranoid".equals(presetLower)) {
        antiBotPreset = presetLower;
      } else {
        errors.add("anti-bot.preset: value must be 'light', 'strict', or 'paranoid'");
      }
    }

    int challengeThreshold = config.getInt("anti-bot.challenge-threshold", 0);
    if (challengeThreshold < 0) {
      errors.add("anti-bot.challenge-threshold: value must be non-negative");
    }

    int denyThreshold = config.getInt("anti-bot.deny-threshold", 0);
    if (denyThreshold < 0) {
      errors.add("anti-bot.deny-threshold: value must be non-negative");
    }

    List<String> allowlistNames = config.getStringList("anti-bot.allowlist-names");
    if (allowlistNames == null) {
      allowlistNames = Collections.emptyList();
    }

    String allowlistFile =
        validateRelativePath(
            "anti-bot.lists.allowlist-file",
            config.getString("anti-bot.lists.allowlist-file", "anti-bot/allowlist.txt"),
            "anti-bot/allowlist.txt",
            errors);

    String greylistFile =
        validateRelativePath(
            "anti-bot.lists.greylist-file",
            config.getString("anti-bot.lists.greylist-file", "anti-bot/greylist.txt"),
            "anti-bot/greylist.txt",
            errors);

    String blocklistFile =
        validateRelativePath(
            "anti-bot.lists.blocklist-file",
            config.getString("anti-bot.lists.blocklist-file", "anti-bot/blocklist.txt"),
            "anti-bot/blocklist.txt",
            errors);

    int joinRateWindowSeconds = config.getInt("anti-bot.join-rate.window-seconds", 60);
    if (joinRateWindowSeconds < 10 || joinRateWindowSeconds > 600) {
      errors.add("anti-bot.join-rate.window-seconds: value must be between 10 and 600 seconds");
    }

    List<String> rawSuspiciousPatterns = config.getStringList("anti-bot.names.suspicious-patterns");
    if (rawSuspiciousPatterns == null) {
      rawSuspiciousPatterns = Collections.emptyList();
    }
    List<Pattern> compiledSuspiciousPatterns = new ArrayList<>();
    for (String patStr : rawSuspiciousPatterns) {
      if (patStr != null && !patStr.isBlank()) {
        try {
          compiledSuspiciousPatterns.add(Pattern.compile(patStr));
        } catch (PatternSyntaxException e) {
          errors.add(
              "anti-bot.names.suspicious-patterns: invalid regular expression '" + patStr + "'");
        }
      }
    }

    boolean seriesDetection = config.getBoolean("anti-bot.names.series-detection", true);
    int seriesWindowSeconds = config.getInt("anti-bot.names.series-window-seconds", 600);
    if (seriesWindowSeconds < 10 || seriesWindowSeconds > 3600) {
      errors.add("anti-bot.names.series-window-seconds: value must be between 10 and 3600 seconds");
    }

    int brandCheckDelaySeconds = config.getInt("anti-bot.client.brand-check-delay-seconds", 3);
    if (brandCheckDelaySeconds < 1 || brandCheckDelaySeconds > 30) {
      errors.add(
          "anti-bot.client.brand-check-delay-seconds: value must be between 1 and 30 seconds");
    }

    List<String> blockedBrands = config.getStringList("anti-bot.client.blocked-brands");
    if (blockedBrands == null) {
      blockedBrands = Collections.emptyList();
    }

    int codeLength = config.getInt("anti-bot.challenge.code-length", 5);
    if (codeLength < 4 || codeLength > 8) {
      errors.add("anti-bot.challenge.code-length: value must be between 4 and 8");
    }

    int ttlSeconds = config.getInt("anti-bot.challenge.ttl-seconds", 30);
    if (ttlSeconds < 10 || ttlSeconds > 120) {
      errors.add("anti-bot.challenge.ttl-seconds: value must be between 10 and 120 seconds");
    }

    int maxAttempts = config.getInt("anti-bot.challenge.max-attempts", 3);
    if (maxAttempts < 1 || maxAttempts > 10) {
      errors.add("anti-bot.challenge.max-attempts: value must be between 1 and 10");
    }

    boolean attackModeEnabled = config.getBoolean("anti-bot.attack-mode.enabled", true);
    int triggerJoinsPer10s = config.getInt("anti-bot.attack-mode.trigger-joins-per-10s", 0);
    if (triggerJoinsPer10s < 0) {
      errors.add("anti-bot.attack-mode.trigger-joins-per-10s: value must be non-negative");
    }

    int cooldownSeconds = config.getInt("anti-bot.attack-mode.cooldown-seconds", 120);
    if (cooldownSeconds < 30 || cooldownSeconds > 3600) {
      errors.add(
          "anti-bot.attack-mode.cooldown-seconds: value must be between 30 and 3600 seconds");
    }

    Map<String, Integer> weightsMap = new HashMap<>();
    ConfigurationSection weightsSection = config.getConfigurationSection("anti-bot.weights");
    if (weightsSection != null) {
      for (String weightKey : weightsSection.getKeys(false)) {
        if (!KNOWN_SIGNAL_CODES.contains(weightKey)) {
          errors.add("anti-bot.weights." + weightKey + ": unknown signal code '" + weightKey + "'");
        } else {
          int points = weightsSection.getInt(weightKey);
          if (points < -100 || points > 200) {
            errors.add("anti-bot.weights." + weightKey + ": points must be between -100 and 200");
          } else {
            weightsMap.put(weightKey, points);
          }
        }
      }
    }

    boolean bedrockEnabled = config.getBoolean("bedrock.enabled", true);
    boolean bedrockAutoRegister = config.getBoolean("bedrock.auto-register", true);
    boolean bedrockAutoLogin = config.getBoolean("bedrock.auto-login", true);
    boolean bedrockRequireFloodgate = config.getBoolean("bedrock.require-floodgate", true);
    boolean bedrockUseFloodgateUuid =
        config.getBoolean("bedrock.identity.use-floodgate-uuid", true);
    boolean bedrockPreventNameCollision =
        config.getBoolean("bedrock.identity.prevent-name-collision", true);
    boolean bedrockGenerateRandomPassword =
        config.getBoolean("bedrock.security.generate-random-password", true);
    boolean bedrockNeverLogGeneratedPassword =
        config.getBoolean("bedrock.security.never-log-generated-password", true);
    int bedrockPasswordLength = config.getInt("bedrock.security.password-length", 32);
    boolean bedrockBypassPasswordLogin =
        config.getBoolean("bedrock.behavior.bypass-password-login", true);
    boolean bedrockBypassLoginDialog =
        config.getBoolean("bedrock.behavior.bypass-login-dialog", true);

    if (bedrockEnabled) {
      if (!bedrockRequireFloodgate) {
        errors.add(
            "bedrock.require-floodgate: value must be true; Bedrock identity requires Floodgate"
                + " verification");
      }
      if (!bedrockUseFloodgateUuid) {
        errors.add(
            "bedrock.identity.use-floodgate-uuid: value must be true; the Floodgate UUID is the"
                + " trusted Bedrock identity");
      }
      if (!bedrockNeverLogGeneratedPassword) {
        errors.add(
            "bedrock.security.never-log-generated-password: value must be true; generated"
                + " credentials must never be logged");
      }
      if (bedrockAutoRegister && !bedrockGenerateRandomPassword) {
        errors.add(
            "bedrock.security.generate-random-password: value must be true when"
                + " bedrock.auto-register is enabled");
      }
      if (!com.syauth.core.bedrock.BedrockPasswordGenerator.isValidLength(bedrockPasswordLength)) {
        errors.add("bedrock.security.password-length: value must be between 16 and 64");
      } else if (bedrockPasswordLength < minLength) {
        errors.add(
            "bedrock.security.password-length: value must be at least auth.password.min-length ("
                + minLength
                + ")");
      }
      if (bedrockAutoRegister && !bedrockAutoLogin) {
        warnings.add(
            "bedrock.auto-login is false while bedrock.auto-register is true; newly registered"
                + " Bedrock players will be prompted for a password they never see");
      }
      if (!bedrockBypassPasswordLogin) {
        warnings.add(
            "bedrock.behavior.bypass-password-login is false; Bedrock auto-authentication is"
                + " disabled and verified Bedrock players use the standard password flow");
      }
      if (!bedrockBypassLoginDialog) {
        warnings.add(
            "bedrock.behavior.bypass-login-dialog is false; verified Bedrock players run the"
                + " anti-bot captcha flow like Java players and are not auto-authenticated");
      }
    }

    boolean dialogEnabled = config.getBoolean("dialog.enabled", DEFAULT_DIALOG_ENABLED);
    boolean dialogAutoOpen = config.getBoolean("dialog.auto-open", DEFAULT_DIALOG_AUTO_OPEN);
    boolean dialogReopenOnFailure =
        config.getBoolean("dialog.reopen-on-failure", DEFAULT_DIALOG_REOPEN_ON_FAILURE);
    boolean dialogShowSessionInfo =
        config.getBoolean("dialog.show-session-information", DEFAULT_DIALOG_SHOW_SESSION_INFO);
    boolean dialogLoginEnabled = config.getBoolean("dialog.login.enabled", true);
    String dialogLoginTitle = config.getString("dialog.login.title", DEFAULT_DIALOG_LOGIN_TITLE);
    if (dialogLoginTitle == null || dialogLoginTitle.isBlank()) {
      errors.add("dialog.login.title: must not be blank");
      dialogLoginTitle = DEFAULT_DIALOG_LOGIN_TITLE;
    }
    String dialogLoginDescription =
        config.getString("dialog.login.description", DEFAULT_DIALOG_LOGIN_DESCRIPTION);
    if (dialogLoginDescription == null || dialogLoginDescription.isBlank()) {
      errors.add("dialog.login.description: must not be blank");
      dialogLoginDescription = DEFAULT_DIALOG_LOGIN_DESCRIPTION;
    }
    boolean dialogRegisterEnabled = config.getBoolean("dialog.register.enabled", true);
    String dialogRegisterTitle =
        config.getString("dialog.register.title", DEFAULT_DIALOG_REGISTER_TITLE);
    if (dialogRegisterTitle == null || dialogRegisterTitle.isBlank()) {
      errors.add("dialog.register.title: must not be blank");
      dialogRegisterTitle = DEFAULT_DIALOG_REGISTER_TITLE;
    }
    String dialogRegisterDescription =
        config.getString("dialog.register.description", DEFAULT_DIALOG_REGISTER_DESCRIPTION);
    if (dialogRegisterDescription == null || dialogRegisterDescription.isBlank()) {
      errors.add("dialog.register.description: must not be blank");
      dialogRegisterDescription = DEFAULT_DIALOG_REGISTER_DESCRIPTION;
    }
    boolean dialogAllowCommandFallback =
        config.getBoolean(
            "dialog.behavior.allow-command-fallback", DEFAULT_DIALOG_ALLOW_COMMAND_FALLBACK);
    boolean dialogCloseAfterSuccess =
        config.getBoolean(
            "dialog.behavior.close-after-success", DEFAULT_DIALOG_CLOSE_AFTER_SUCCESS);
    boolean dialogPreventUnauthenticatedInteraction =
        config.getBoolean(
            "dialog.behavior.prevent-unauthenticated-interaction",
            DEFAULT_DIALOG_PREVENT_UNAUTH_INTERACTION);

    SyAuthConfig.DialogConfig dialogConfig =
        new SyAuthConfig.DialogConfig(
            dialogEnabled,
            dialogAutoOpen,
            dialogReopenOnFailure,
            dialogShowSessionInfo,
            new SyAuthConfig.LoginDialogConfig(
                dialogLoginEnabled, dialogLoginTitle, dialogLoginDescription),
            new SyAuthConfig.RegisterDialogConfig(
                dialogRegisterEnabled, dialogRegisterTitle, dialogRegisterDescription),
            new SyAuthConfig.DialogBehaviorConfig(
                dialogAllowCommandFallback,
                dialogCloseAfterSuccess,
                dialogPreventUnauthenticatedInteraction));

    String networkSecret = config.getString("network.shared-secret", "");
    if (networkSecret == null) {
      networkSecret = "";
    }
    if (!networkSecret.isEmpty() && networkSecret.trim().length() < 16) {
      errors.add("network.shared-secret: must be at least 16 characters when set");
    }
    SyAuthConfig.NetworkConfig networkConfig = new SyAuthConfig.NetworkConfig(networkSecret.trim());

    if (!errors.isEmpty()) {
      return new ConfigLoadResult.Failure(errors, warnings);
    }

    SyAuthConfig.AuthConfig authConfig =
        new SyAuthConfig.AuthConfig(
            loginTimeoutSeconds,
            reminderIntervalSeconds,
            maxFailedAttempts,
            requirePasswordConfirmation,
            namePattern != null ? namePattern : DEFAULT_NAME_PATTERN,
            compiledNamePattern != null
                ? compiledNamePattern
                : Pattern.compile(DEFAULT_NAME_PATTERN),
            new SyAuthConfig.PasswordConfig(
                minLength, maxLength, passwordBlacklist, passwordRejectNameSubstring),
            extraAllowedCommands);

    SyAuthConfig.HashingConfig hashingConfig =
        new SyAuthConfig.HashingConfig(memoryKib, iterations, parallelism, threads, queueSize);

    SyAuthConfig.StorageConfig storageConfig =
        new SyAuthConfig.StorageConfig(
            storageType != null ? storageType : DEFAULT_STORAGE_TYPE,
            sqliteFile != null ? sqliteFile : DEFAULT_STORAGE_SQLITE_FILE,
            new SyAuthConfig.MysqlConfig(
                mysqlHost,
                mysqlPort,
                mysqlDatabase,
                mysqlUsername,
                mysqlPassword,
                mysqlParameters,
                new SyAuthConfig.PoolConfig(
                    mysqlPoolMax,
                    mysqlPoolMinIdle,
                    mysqlConnTimeout,
                    mysqlIdleTimeout,
                    mysqlMaxLifetime)));

    SyAuthConfig.PrivacyConfig privacyConfig = new SyAuthConfig.PrivacyConfig(storeIp);

    SyAuthConfig.IpConfig ipConfig =
        new SyAuthConfig.IpConfig(treatLoopbackAsUnusable, exemptAddresses);

    SyAuthConfig.SessionConfig sessionConfig =
        new SyAuthConfig.SessionConfig(
            sessionEnabled,
            sessionTimeoutMinutes,
            shareAcrossServers,
            sessionExpirationMinutes,
            refreshOnActivity,
            invalidateOnLogout,
            invalidateOnPasswordChange,
            invalidateOnIpChange,
            new SyAuthConfig.SessionSecurity(
                bindToUuid, useSecureTokens, neverStorePlaintextTokens, preventSessionReplay));

    SyAuthConfig.BruteForceConfig bruteForceConfig =
        new SyAuthConfig.BruteForceConfig(
            bruteForceEnabled,
            windowSeconds,
            backoffMultiplier,
            maxLockSeconds,
            new SyAuthConfig.ThrottleScopeConfig(nameIpMaxFailures, nameIpBaseLockSeconds),
            new SyAuthConfig.ThrottleScopeConfig(ipMaxFailures, ipBaseLockSeconds),
            new SyAuthConfig.ThrottleScopeConfig(nameMaxFailures, nameBaseLockSeconds));

    SyAuthConfig.RegistrationConfig registrationConfig =
        new SyAuthConfig.RegistrationConfig(maxAccountsPerIp);

    SyAuthConfig.AuditConfig auditConfig =
        new SyAuthConfig.AuditConfig(auditEnabled, auditRetentionDays);

    SyAuthConfig.AntiBotConfig antiBotConfig =
        new SyAuthConfig.AntiBotConfig(
            antiBotEnabled,
            antiBotMode,
            antiBotPreset,
            challengeThreshold,
            denyThreshold,
            allowlistNames,
            new SyAuthConfig.ListsConfig(allowlistFile, greylistFile, blocklistFile),
            new SyAuthConfig.JoinRateConfig(joinRateWindowSeconds),
            new SyAuthConfig.NamesConfig(
                rawSuspiciousPatterns,
                compiledSuspiciousPatterns,
                seriesDetection,
                seriesWindowSeconds),
            new SyAuthConfig.ClientConfig(brandCheckDelaySeconds, blockedBrands),
            new SyAuthConfig.ChallengeConfig(codeLength, ttlSeconds, maxAttempts),
            new SyAuthConfig.AttackModeConfig(
                attackModeEnabled, triggerJoinsPer10s, cooldownSeconds),
            weightsMap);

    SyAuthConfig.BedrockConfig bedrockConfig =
        new SyAuthConfig.BedrockConfig(
            bedrockEnabled,
            bedrockAutoRegister,
            bedrockAutoLogin,
            bedrockRequireFloodgate,
            new SyAuthConfig.IdentityConfig(bedrockUseFloodgateUuid, bedrockPreventNameCollision),
            new SyAuthConfig.SecurityConfig(
                bedrockGenerateRandomPassword,
                bedrockNeverLogGeneratedPassword,
                bedrockPasswordLength),
            new SyAuthConfig.BehaviorConfig(bedrockBypassPasswordLogin, bedrockBypassLoginDialog));

    SyAuthConfig resultConfig =
        new SyAuthConfig(
            configVersion,
            language,
            authConfig,
            hashingConfig,
            storageConfig,
            privacyConfig,
            ipConfig,
            sessionConfig,
            bruteForceConfig,
            registrationConfig,
            auditConfig,
            antiBotConfig,
            bedrockConfig,
            dialogConfig,
            networkConfig);

    return new ConfigLoadResult.Success(resultConfig, warnings);
  }

  private static String validateRelativePath(
      String key, String val, String defaultVal, List<String> errors) {
    if (val == null || val.isBlank()) {
      errors.add(key + ": path cannot be blank");
      return defaultVal;
    }
    if (val.contains("..")) {
      errors.add(key + ": path must not contain '..'");
      return defaultVal;
    }
    try {
      Path p = Path.of(val);
      if (p.isAbsolute()) {
        errors.add(key + ": path must be a relative path inside plugin folder");
        return defaultVal;
      }
    } catch (Exception e) {
      errors.add(key + ": invalid path format");
      return defaultVal;
    }
    return val;
  }
}
