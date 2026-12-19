# Architecture

## Modules

```
syauth/
  core/              no Bukkit/Paper/Adventure imports
  platform-paper/    plugin entry point, listeners, commands, messages, config, scheduler adapter
  api/               public interfaces and events for other plugins
```

Dependencies: `platform-paper` -> `core`, `api`. `api` -> paper-api (compileOnly). `core` -> JDK, Bouncy Castle (lightweight Argon2 API only). A later `platform-velocity` module reuses `core`.

## Packages (target layout; create them when the task needs them)

```
com.syauth.core
  account/    Account, NameNormalizer, NameValidator, PasswordPolicy, AccountService
  antibot/    AntiBotAction, AssessmentStore, AttackMode, ChallengeHistory, ChallengeService, Decision, JoinRateTracker, NameHeuristics, NameSeriesTracker, RiskAssessment, RiskEngine, RiskInput, RiskPresets, Signal
  audit/      AuditEvent, AuditType, AuditDetail, AuditService
  auth/       AuthState, AuthStateRegistry, SessionStore, LoginThrottle, result types (sealed interfaces)
  crypto/     PasswordHasher, Argon2idHasher, HashParams, PhcFormat, HashService
  net/        CidrSet, IpListLoader, IpPolicy
  storage/    AccountRepository, SqliteAccountRepository, Migrations, StorageExecutor, StorageException

com.syauth.platform.paper
  SyAuthPlugin
  antibot/    AntiBotService
  scheduler/  SchedulerAdapter, BukkitSchedulerAdapter
  config/     SyAuthConfig (immutable, validated), ConfigLoader
  message/    MessageCatalog, MessageService
  listener/   PreLoginListener, JoinQuitListener, RestrictionListener, CommandGate
  command/    LoginCommand, RegisterCommand, ChangePasswordCommand, UnregisterCommand, LogoutCommand, CaptchaCommand, AdminCommand, AdminTabCompleter
  logging/    SensitiveCommandMatcher, CommandLogFilter
  guard/      FailClosedGuard

com.syauth.api
  SyAuthApi, SyAuthProvider, events/ (PlayerAuthenticatedEvent, AuthMethod)
```

## Startup and failure behavior

The plugin initializes in `onEnable` using a strict fail-closed sequence:

1. **Paper platform check**: Verify server software is Paper or a supported fork (e.g. Purpur). If Spigot or CraftBukkit, log severe message and disable plugin.
2. **Runtime requirements check**: Verify required runtime classes (`org.sqlite.JDBC`, `org.apache.logging.log4j.core.Logger`, `net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer`). If any are missing, log SEVERE by name and trigger fail-closed mode.
3. **Configuration validation**: Save defaults if absent, validate `config.yml` via `ConfigLoader`. If invalid, log each error and trigger fail-closed mode.
4. **Message system**: Load language catalogs (`MessageCatalog`, `MessageService`).
5. **Fail-closed guard**: If any step after the Paper check fails or throws an unexpected `Throwable`, `FailClosedGuard` is registered immediately at priority `LOWEST` on both `AsyncPlayerPreLoginEvent` and `PlayerLoginEvent` to refuse all connections with `error.unavailable`. Any players currently online are kicked on the main thread via `SchedulerAdapter`. Once installed, no further listeners, commands, or tasks may register, and the plugin remains enabled so offline-mode servers stay protected.


## Threads

| Thread | Allowed | Forbidden |
|---|---|---|
| Server main thread | Bukkit API, building messages, kicking, fast in-memory lookups | database, hashing, blocking waits |
| Storage executor (1 thread) | JDBC calls | Bukkit API |
| Hash executor (bounded pool) | Argon2id hash/verify | Bukkit API, JDBC |
| Async pre-login thread (Paper) | blocking storage lookup with a timeout (5 s) | Bukkit API |

- SQLite allows one writer. One storage thread owns the connection and serializes all access, so no connection pool is needed in v1.
- Hash executor: threads = clamp(cores / 2, 1, 4), queue capacity 32 (both configurable). When the queue is full the call returns `Busy` immediately. It never blocks the caller and never grows the queue.
- Argon2id memory is allocated per running hash, so peak memory is about `memory-kib * threads`. Keep that in mind when changing defaults.
- Callbacks from async work to Bukkit objects always go through `SchedulerAdapter.runSync(...)`.

## Identity

Accounts are keyed by `name_lower` (the player name lower-cased with `Locale.ROOT`), not by UUID. On offline-mode servers the UUID is derived from the exact-case name, so `Steve` and `steve` get different UUIDs while being the same person to every human. Keying by UUID would allow two accounts for one name. `real_name` keeps the casing the player registered with.

## Data model (schema version 3, tracked with `PRAGMA user_version`)

```sql
CREATE TABLE accounts (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  name_lower    TEXT    NOT NULL UNIQUE,
  real_name     TEXT    NOT NULL,
  password_hash TEXT    NOT NULL,   -- PHC string, see SECURITY.md
  registered_at INTEGER NOT NULL,   -- epoch milliseconds, UTC
  registered_ip TEXT,
  last_login_at INTEGER,
  last_ip       TEXT
);
CREATE INDEX idx_accounts_last_ip ON accounts(last_ip);
CREATE INDEX idx_accounts_registered_ip ON accounts(registered_ip); -- added in schema v2

CREATE TABLE audit_log (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  at         INTEGER NOT NULL,   -- epoch ms, UTC
  event      TEXT    NOT NULL,
  name_lower TEXT,
  ip         TEXT,
  detail     TEXT
);
CREATE INDEX idx_audit_name_at ON audit_log(name_lower, at);
CREATE INDEX idx_audit_at ON audit_log(at); -- added in schema v3
```

Migrations are an ordered list of SQL scripts applied in one transaction each. A database whose `user_version` is higher than the plugin knows must make the plugin refuse to start, not attempt to read it.

## Storage interface

`AccountRepository` has blocking methods and is only called from the storage executor:

```
Optional<Account> findByNameLower(String nameLower)
boolean           insert(NewAccount account)          // false if name_lower already exists
InsertOutcome     insertLimited(NewAccount account, int maxPerIp) // atomic insert subject to IP limit
boolean           updatePasswordHash(String nameLower, String phcHash)
void              recordLogin(String nameLower, long atMillis, String ip)
boolean           delete(String nameLower)
void              insertAuditEvents(List<AuditEvent> events)
List<AuditEvent>  findAuditLogsByName(String nameLower, int limit)
int               purgeAuditLogsOlderThan(long epochMillis)
```

A MySQL/MariaDB implementation is added later behind the same interface.

## Player auth state

```
AuthState: UNAUTHENTICATED_NEW | UNAUTHENTICATED_REGISTERED | AUTHENTICATED
```

`AuthStateRegistry` maps name key -> state in a `ConcurrentHashMap`. A key that is absent means unauthenticated. `isAuthenticated(key)` returns true only for an explicit `AUTHENTICATED` entry. Later stages add `CHALLENGE` and `SESSION_RESTORED`; keep the enum open to that.

## Public API and Events

The `api` module provides programmatic integration for external plugins:

- `SyAuthApi`: Thread-safe query interface (`isAuthenticated(Player)`, `isAuthenticated(String)`, `isRegistered(String)`).
- `SyAuthProvider`: Static accessor with fail-closed semantics (throws `IllegalStateException` if disabled or guard is installed). Also registered to Bukkit's `ServicesManager`.
- `PlayerAuthenticatedEvent`: Informative synchronous event fired on the main thread when a player completes authentication (`LOGIN`, `REGISTER`, or `FORCED`).

## Player flow (Stage 1 to Stage 3)

```
connect
  -> AsyncPlayerPreLoginEvent: validate name against regex, reject if name reserved,
     record attempt in JoinRateTracker and check AttackMode triggers.
     Look up account in storage (5s timeout, fail closed on error/timeout), obtaining registration status and stored last IP.
     Anti-bot RiskEngine.safeEvaluate():
       - Matches CIDR lists (allowlist, greylist, blocklist), name heuristics, series tracker, rate limits, attack mode.
       - Stores assessment in ring buffer; audits non-ALLOW assessments (ANTIBOT_ASSESSED).
       - In enforce mode: DENY immediately disallows connection (antibot.denied) and audits ANTIBOT_DENIED;
         CHALLENGE flags PreLoginCache entry as challengeRequired.
     Store result in PreLoginCache (30s TTL).
  -> PlayerLoginEvent (HIGHEST): reserve name with connection UUID via NameReservations.
     PlayerLoginEvent (MONITOR): release name reservation if result was denied by any plugin.
  -> PlayerJoinEvent (LOWEST): claim PreLoginCache entry (kick with error.session-lost if absent).
     If session restored: state = AUTHENTICATED, bypass challenge and login prompts.
     If challengeRequired and no session:
       - ChallengeService generates secure alphanumeric code.
       - Display prompt in chat and Adventure title; pause login timeout; audit CHALLENGE_STARTED.
       - /login and /register commands are gated until challenge is completed.
     If no challenge required:
       - Set state to UNAUTHENTICATED_NEW or UNAUTHENTICATED_REGISTERED, start auth session.
  -> Post-join brand & locale check (after brand-check-delay-seconds):
     For unauthenticated players, inspect brand and locale. Re-evaluate risk; kick on DENY, trigger challenge if CHALLENGE.
  -> /captcha <code>:
     Case-insensitive constant-time submission to ChallengeService.
     - PASSED: challenge cleared, audits CHALLENGE_PASSED, displays login/register prompt, starts login timeout.
     - WRONG: shows remaining attempts.
     - TOO_MANY / EXPIRED: kicks with challenge.failed, records IP failure in ChallengeHistory, audits CHALLENGE_FAILED.
  -> Auth Session (PlayerAuthCoordinator): 20-tick auditor sends periodic reminders and kicks on timeout.
  -> /register or /login -> AccountService -> success: state = AUTHENTICATED, fire PlayerAuthenticatedEvent.
  -> PlayerQuitEvent: remove auth state, release name reservation, terminate auth session, clear pending challenge.
```

## Versioning of this document

When a task changes any of the above, the task must update this file in the same change.



## Bedrock authentication subsystem (SyAuth)

New modules for built-in Floodgate-verified Bedrock authentication, layered on the existing
architecture without changing it:

```
com.syauth.core.bedrock
  BedrockAuthOutcome        sealed result type: ExistingAuthenticated, ExistingNotAutoLoggedIn,
                           AutoRegistered, NotRegistered, NameCollision, IpLimit, Busy, Failure
  BedrockPasswordGenerator  SecureRandom credentials (56-char unambiguous alphabet, 16..64)
com.syauth.core.account
  AccountService.bedrockAuthenticate(...)  UUID-first identity resolution, auto-registration
                           through the existing inFlightNames / storage / hash pipeline
  AccountPlatform, Account(+uuid, platform), NewAccount(+uuid, platform)
com.syauth.core.storage
  AccountRepository.findByUuid, SqliteAccountRepository schema migration 4 (uuid + platform
  columns, unique partial index on uuid)
com.syauth.platform.paper.bedrock
  BedrockIdentity           value object for a verified Floodgate identity
  FloodgateBridge           interface (no Floodgate types in signatures)
  FloodgateApiBridge        the only class importing org.geysermc.floodgate; package-private
  UnavailableFloodgateBridge fail-closed implementation used without Floodgate
  FloodgateBridgeFactory    Class.forName pre-check before instantiating the real bridge
  BedrockAuthService        orchestration: pre-login identity gate, join handling, main-thread
                           completion via SchedulerAdapter, audit, collision kicking
```

Threading: identity resolution happens on the main thread during join; account lookup, password
generation, hashing, and persistence run on the storage/hash executors; results return to the main
thread through `SchedulerAdapter.runSync`. No Floodgate call, database operation, or hash runs on
the main thread, and no Bukkit object is touched from an executor thread.

Join decision point: `JoinQuitListener` (LOWEST) consumes the pre-login cache entry exactly once.
When `BedrockAuthService.shouldHandleJoin(player, challengeRequired)` returns true it hands the join
over; otherwise the original prompt/session-restore/captcha flow runs unchanged. There is no second
listener competing for the same pre-login entry.

## Versioning of this document

When a task changes any of the above, the task must update this file in the same change.
