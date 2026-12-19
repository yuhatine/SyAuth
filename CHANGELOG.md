# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.2.0] - 2026-12-19

> Entries below this line describe the **SyAuth** fork. Entries after the `SwiftLogin upstream
> history` marker are preserved verbatim from the original upstream repository, including its
> historical `/swiftlogin` references.

### Added

- **MySQL/MariaDB storage** (`storage.type: mysql`): HikariCP pool, `MySQLAccountRepository` with
  idempotent DDL, `syauth_meta` schema versioning, utf8mb4 tables, INSERT IGNORE conflict handling;
  SQLite unchanged. `/syauth migrate mysql backup-confirmed` copies accounts and audit history
  additively (read-only source, conflicts skipped, never overwritten).
- **Persistent cross-server sessions**: `syauth_sessions` table with SecureRandom tokens stored as
  SHA-256 only, server-side expiry, revocation (logout, password change, admin), sliding refresh
  when enabled, `/syauth session [revoke|revokeall]`, and `PlayerSession*`/`PlayerUnauthenticated`/
  `PlayerServerSwitch` public events. Online players are revalidated from the database so expired
  or revoked sessions can never linger in memory.
- **Velocity proxy module** (`SyAuth-velocity-*.jar`, Velocity 4 API): authentication gate,
  initial-server routing, server-switch enforcement, HMAC-signed `syauth:v1` plugin messages
  (versioned, timestamped, nonced, replay-guarded, never client-originated), and background
  session revalidation. Database polling remains authoritative when no shared secret is set.
- **Authentication dialogs** (native Paper Dialog API via runtime reflection, Paper 1.21.7+):
  login, registration, and status dialogs with command/chat fallback on older versions; same
  `AccountService` pipeline as the commands, duplicate-submission guards, reopen on failure,
  `/syauth dialog` status dialog (`syauth.dialog` permission).
- Configuration v5: `storage.mysql.*`, `session.share-across-servers` and related settings with
  security invariants, `network.shared-secret`, `dialog.*`.
- Tests: MySQL/MariaDB integration suites (real MariaDB locally, CI database matrix), session
  suites, network codec/replay-guard, Velocity gate/config, dialog orchestration; Paper boot
  matrix now verifies per-version dialog availability.

- Fork of `omnifyproject/SwiftLogin` rebranded to **SyAuth**: `com.syauth.*` packages, `SyAuth`
  plugin name, `/syauth` command with aliases `/sya` and `/slogin`, `syauth.*` permission nodes,
  `SyAuth-<version>.jar` artifact, rebranded messages and documentation.
- Built-in Floodgate-verified Bedrock Xbox authentication: `FloodgateBridge` with class-isolated
  `FloodgateApiBridge`, `BedrockAuthService`, and UUID-first account identity.
- Automatic Bedrock registration with internally generated 32-character `SecureRandom` passwords
  hashed through the existing Argon2id pipeline (`BEDROCK_AUTO_REGISTER`).
- Automatic Bedrock login for existing accounts (`BEDROCK_AUTO_LOGIN`) with IP session-restore
  precedence rules and last-login recording.
- Java/Bedrock username collision protection: name lookups detect collisions, never grant access;
  `bedrock.identity.prevent-name-collision` disconnects colliding Bedrock players; accounts are
  never merged automatically.
- `bedrock.*` configuration section with fail-closed validation of identity/security invariants.
- Schema version 4 migration adding `uuid` and `platform` columns with a unique partial index.
- Public API additions: `SyAuthApi.isBedrockAccount`, `PlayerAuthenticatedEvent.isBedrock`,
  `AuthMethod.BEDROCK_AUTO_LOGIN`, `AuthMethod.BEDROCK_AUTO_REGISTER`; `/syauth info` shows the
  account platform.
- Paper compatibility boot-test script (`scripts/paper-compat-test.sh`) and a
  `Paper Compatibility` GitHub Actions workflow covering 1.21.4, 1.21.9, 1.21.11 and 26.1–26.4.
- Documentation set: README, `docs/INSTALLATION.md`, `docs/BEDROCK-AUTHENTICATION.md`,
  `docs/COMMANDS.md`, `docs/PERMISSIONS.md`, `docs/API.md`, `docs/MIGRATION.md`, plus updates to
  `docs/COMPATIBILITY.md`, `docs/CONFIGURATION.md`, `docs/ARCHITECTURE.md`, `docs/SECURITY.md`,
  and `docs/MANUAL_TESTS.md`.

### Changed

- `config-version` bumped from 3 to 4 (back-compatible: older configs load with a warning).
- Admin usage text now shows `/syauth`; the legacy `/slogin` alias still works.
- `Third-party notices` renamed to `THIRD-PARTY-NOTICES.md` with FloodPass, Floodgate API, and
  SwiftLogin attribution sections.

### Fixed / Preserved

- Original upstream history, authorship, `AGENTS.md`, `prompts/`, and third-party notices remain
  intact. No license is added: the upstream repository ships no license, so redistribution
  requires the original copyright holder's authorization (documented in `PLAN.md`).

---

## SwiftLogin upstream history (preserved verbatim)

## [Unreleased]

- Anti-bot foundation data structures and heuristic analysis engines (`CidrSet`, `IpListLoader`, `JoinRateTracker`, `NameHeuristics`, `NameSeriesTracker`).
- CIDR IP address set parsing with O(log n) binary search over sorted merged intervals, IPv4-mapped IPv6 unwrapping, prefix validation (/8 for IPv4, /16 for IPv6), and line-numbered error recovery.
- Bundled template IP list files (`anti-bot/allowlist.txt`, `greylist.txt`, `blocklist.txt`) and atomic file reloading (`IpListLoader`).
- DNS-free literal IP key extraction (`IpPolicy.keyFromText`) for database-stored addresses.
- Global and per-IP join rate frequency tracking (`JoinRateTracker`) using 1-second buckets and 100,000 capacity bounds.
- Username heuristic analysis (`NameHeuristics`) with regex matching, digit-heavy ratio testing, and automated series key clustering (`NameSeriesTracker`).
- Configuration specification version 3 with comprehensive validated `anti-bot.*` settings block and `docs/ANTIBOT.md` documentation.
- Pure risk scoring engine (`RiskEngine`, `RiskAssessment`, `RiskPresets`, `Signal`, `RiskInput`, `AssessmentStore`) with overridable signal weights, ring-buffered forensic history, and observe/enforce modes.
- In-memory captcha challenge subsystem (`ChallengeService`, `ChallengeHistory`) generating secure disambiguated codes with constant-time verification, bounded attempts, and `/captcha` (`/verify`) enforcement.
- Post-join client brand and locale heuristic inspection via non-deprecated Paper 1.18.2 APIs.
- Automated join flood attack mode detection (`AttackMode`) tracking 10-second connection rates with cooldown recovery and manual administrative lockdown.
- Anti-bot administrative commands (`/swiftlogin antibot status`, `/swiftlogin antibot lockdown <on|off>`, `/swiftlogin antibot score <player>`) and tab completion.
- Hot list reloading with syntax/IO error reporting to sender via `/swiftlogin reload`.
- Node.js bot simulator tool (`tools/botsim`) using Mineflayer to test join floods and attack mode responsiveness against local servers.

- Schema version 3 migration adding `audit_log` table with indexes on `(name_lower, at)` and `(at)`.
- Non-blocking security and administrative event auditing service (`AuditService`, `AuditEvent`, `AuditType`, `AuditDetail`) with bounded memory buffer (10,000 events) and rate-limited drop warnings under flood.
- Periodic batch persistence every 2 seconds on the storage executor thread and graceful shutdown queue flushing.
- Automated audit log retention pruning (`audit.retention-days: 90`) every 24 hours.
- Administrative audit inspection command (`/swiftlogin audit <player> [count]`) displaying chronological forensic records in UTC.
- Audit instrumentation across authentication, lockout, session restoration, pre-login denials, registration limits, and administrative commands.
- Common password blacklist loading from bundled SecLists 10k dataset (`PasswordBlacklist`) with automatic whitespace/comment stripping and case-normalization.
- Expanded password complexity verification (`PasswordPolicy`) enforcing checks against common passwords, username substring containment, and single repeated characters in strict evaluation order.
- Configurable password complexity options (`auth.password.blacklist`, `auth.password.reject-name-substring`).
- Bundled third-party license notices (`THIRD_PARTY_NOTICES.txt`) packaged into plugin shadow jar for SecLists and Bouncy Castle distributions.
- Schema version 2 migration creating `idx_accounts_registered_ip` index on `accounts(registered_ip)`.
- Atomic per-IP account registration limiting (`AccountRepository.insertLimited`, `RegisterResult.IpLimitReached`) configured via `registration.max-accounts-per-ip`.
- Bypass permission `swiftlogin.bypass.ip-limit` allowing privileged users to bypass registration IP limits.
- Multi-scope login failure throttle (`LoginThrottle`) supporting `NAME_IP`, `IP`, and `NAME` scopes with exponential backoff and memory exhaustion protection.
- Duration formatting utility (`DurationFormat`) rendering compact time strings.
- Administrative unlock subcommands (`/swiftlogin unlock <player>` and `/swiftlogin unlock-ip <ip>`) and tab completion.
- IP-based early connection rejection (`error.ip-locked`) in `AsyncPlayerPreLoginEvent`.
- IP policy evaluation (`IpPolicy`) with IPv4 canonicalization, IPv6 /64 prefix aggregation, loopback usability handling, and address exemption.
- In-memory auto-login session management (`SessionStore`) bound to name and IP keys with 50,000 capacity limit and periodic cleanup.
- Configurable auto-login session restoration on join (`AuthMethod.SESSION`) and automatic invalidation on logout, password changes, unregistration, and admin actions.
- Multi-module Gradle build (`core`, `platform-paper`, `api`) targeting Java 17 and Paper 1.18.2 API.
- Plugin bootstrap with Paper platform detection and `ParsedVersion` parsing.
- Scheduler adapter interface and Bukkit scheduler implementation.
- Validated immutable configuration system (`SwiftLoginConfig`, `ConfigLoader`).
- Message catalogs with English (`en.yml`) and Indonesian (`id.yml`) translations and Adventure component rendering.
- Spotless code formatting with google-java-format.
- Test server tasks (`run118`, `run121`, `run26`) via run-paper plugin.
- Continuous integration GitHub Actions workflow (`.github/workflows/build.yml`).
- Fail-closed guard (`FailClosedGuard`) refusing logins and kicking online players upon initialization/configuration failure.
- Runtime requirements verification (`RuntimeRequirements`) for SQLite JDBC, Log4j2, and Adventure legacy serializer.
- Stage 0 manual testing instructions in compatibility documentation.
- Account models (`Account`, `NewAccount`) and lowercase root-locale `NameNormalizer`.
- SQLite storage repository (`SqliteAccountRepository`) with schema version 1 migrations and WAL mode.
- Single-threaded asynchronous `StorageExecutor` on `swiftlogin-storage` thread.
- Argon2id password hashing and constant-time verification (`Argon2idHasher`, `PhcFormat`).
- Bounded asynchronous hashing service (`HashService`) with saturation defense and password zeroing.
- Relocation of Bouncy Castle dependency to `com.swiftlogin.libs.bouncycastle`.
- Username regex validator (`NameValidator`) and password complexity policy (`PasswordPolicy`).
- Core account management service (`AccountService`) with sealed result models for registration, authentication, password changing, unregistration, and admin management.
- Single in-flight operation concurrency control per player name key with immediate `Busy` handling.
- Automatic asynchronous password rehashing upon Argon2id parameter changes during player login.
- Injected `Clock` support and zeroing of password `char[]` buffers in all execution branches.
- Authentication state enum (`AuthState`) and thread-safe `AuthStateRegistry` in `core`.
- Command gating filter (`CommandGate`) in `platform-paper` permitting only login/register variants and configured extra commands.
- Pre-login restriction listener (`RestrictionListener`) cancelling movement, chat, commands, block/item interactions, inventory, vehicles, and damage for unauthenticated players.
- Rate-limited restriction prompt notifications (`restriction.must-login`, `restriction.must-register`) throttled to once every 3 seconds.
- Component initialization wiring in `SwiftLoginPlugin` for `SqliteAccountRepository`, `StorageExecutor`, `HashService`, `AccountService`, and `PlayerAuthCoordinator`.
- Player commands (`/register`, `/login`, `/logout`, `/changepassword`, `/unregister`) and admin command (`/swiftlogin`) with argument validation and secure password handling.
- Consecutive failed login attempt tracking (`FailedAttemptTracker`) with configurable threshold disconnection.
- Dynamic administrative configuration and message catalog reloading with server restart warnings for immutable backend settings.
- Shadow JAR minimization reducing bundle size from ~7.15 MB to ~627 KB while preserving relocated Bouncy Castle Argon2id functionality.
- Connection name reservation registry (`NameReservations`) mapping normalized player names to connection UUIDs to prevent simultaneous connections with duplicate names.
- Complete join lifecycle listeners (`PreLoginListener`, `JoinQuitListener`) featuring regex username validation, 5-second asynchronous account registration lookup with 30-second cache TTL, fail-closed reservation cleanup on denied logins at MONITOR priority, and reload disconnection handling during plugin enable.
- Periodic authentication session auditor (every 20 ticks) dispatching configurable periodic login/register reminder prompts and kicking unauthenticated players upon timeout.
- Command confidentiality Log4j2 filter (`CommandLogFilter`, `SensitiveCommandMatcher`) intercepting and suppressing console logging of authentication commands carrying plaintext passwords.
- Public developer API (`SwiftLoginApi`, `SwiftLoginProvider`, `Bukkit.getServicesManager()`) with full Javadoc.
- Authentication event (`PlayerAuthenticatedEvent`) fired on the main thread with `AuthMethod` (`LOGIN`, `REGISTER`, `FORCED`).
- Comprehensive configuration reference documentation (`docs/CONFIGURATION.md`) covering all keys, ranges, defaults, and reloadability.
- Manual verification testing suite and checklist (`docs/MANUAL_TESTS.md`).
- Administrative `/slogin` command alias inheriting `swiftlogin.admin` permission.
- Log confidentiality filter extension in `SensitiveCommandMatcher` recognizing `slogin` and `swiftlogin:slogin` changepassword executions.
- Dedicated pure `AdminTabCompleter` providing sorted case-insensitive completion for subcommands, online players, unauthenticated players, and empty completion for passwords and unauthorized senders.


