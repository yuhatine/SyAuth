# PLAN-STAGE-3.md — MySQL, Velocity, Persistent Sessions & Authentication Dialogs

Status legend: `[ ]` not started · `[~]` in progress · `[x]` completed · `[!]` deviation/blocker

This is the mandatory planning document for SyAuth Stage 3, written **before any source
modification** and updated after implementation with actual results and deviations.

Repository: `yuhatine/SwiftLogin` fork, branch `development`, HEAD at plan time `d6714d8`.

---

## 1. Current database architecture

- Single SQLite database (`accounts.db` in the plugin folder) accessed through
  `SqliteAccountRepository implements AccountRepository` (core module).
- `AccountRepository` is a **blocking** interface; every call must run on the single storage
  executor thread (`StorageExecutor`, daemon thread `syauth-storage`). Nothing may touch the
  database from the main thread.
- Schema is versioned with `PRAGMA user_version` and a forward-only migration chain
  (v1 accounts table → v2 indexes → v3 `audit_log` → v4 Bedrock identity columns `uuid`,
  `platform` + unique partial index).
- The SQLite JDBC driver is **provided by the Paper server** (`org.sqlite.JDBC`), verified by
  `RuntimeRequirements.check()` at startup; fail-closed guard if missing.
- All auth-related data (accounts, audit log, sessions) must move to the selected backend.

## 2. Existing storage interfaces

- `AccountRepository` (blocking): `findByNameLower`, `findByUuid`, `insert`, `insertLimited`,
  `updatePasswordHash`, `recordLogin`, `delete`, audit-log methods, `close`.
- `SqliteAccountRepository` (SQLite dialect SQL: `ON CONFLICT ... DO NOTHING`, `PRAGMA`,
  partial unique index) and `AccountRepository.InsertOutcome`.
- `StorageExecutor.submit(Callable)` → `CompletableFuture`; the only sanctioned way to reach the
  repository. `AccountService` and `AuditService` already wrap it; all new services must too.
- Test fakes: `AccountServiceTest.FakeAccountRepository`, `SqliteAccountRepositoryTest` (real
  SQLite via `@TempDir`), platform fakes.

## 3. Existing authentication/session architecture

- Pre-login → pre-login cache → join → `PlayerAuthCoordinator` (state machine keyed by name,
  prompts, timeouts, failed attempts, event dispatch).
- Password flow: `AccountService.register/login/changePassword/unregister` (Argon2id, `char[]`
  zeroing, in-flight name guards).
- Bedrock flow: `BedrockAuthService` (UUID-first identity, auto-register/auto-login, collision
  protection) ending in exactly one `coordinator.setAuthenticated` call.
- **Sessions today**: `core/auth/SessionStore` — *in-memory, per-server, IP-keyed* auto-login
  (reconnect within `session.timeout-minutes` from the same IP). No persistence, no cross-server
  sharing, no revocation, no tokens. This is the piece that must be extended into centralized
  persistent sessions.
- Auth events: `PlayerAuthenticatedEvent` with `AuthMethod` (LOGIN, REGISTER, FORCED, SESSION,
  BEDROCK_AUTO_LOGIN, BEDROCK_AUTO_REGISTER).

## 4. Existing account UUID handling

- Accounts carry `uuid` (Floodgate UUID for Bedrock, NULL for legacy Java) and `platform`
  (`JAVA`/`BEDROCK`), schema v4, unique index on `uuid` where not null (NULLs are distinct in
  SQLite/MySQL unique indexes).
- Primary lookup key is still `name_lower` (UNIQUE). For multi-server work the plan keeps the
  name key for display/registration but **sessions bind to `uuid` + `account_id`**, never to the
  name alone (spec §5.3 `bind-to-uuid`).

## 5. Existing Floodgate integration

- `FloodgateBridge` abstraction, class-isolated `FloodgateApiBridge` (`isFloodgateId` pre-login,
  `isFloodgatePlayer`+`getPlayer` on join), `UnavailableFloodgateBridge`, factory with
  `Class.forName` pre-check. Optional `softdepend: [floodgate]`.
- Auto-registration stores hashed generated credentials + Floodgate UUID; collision protection
  prevents cross-platform takeover. **No change required** — sessions attach to whatever identity
  the auth flow produced (Java password auth or Bedrock auto-auth) and Floodgate verification is
  never weakened (§5.6 requirement satisfied by construction: sessions are a *consequence* of
  successful authentication, never an identity source).

## 6. Current plugin API

- `com.syauth.api`: `SyAuthApi` (isAuthenticated/isRegistered/isBedrockAccount),
  `SyAuthProvider`, `PlayerAuthenticatedEvent`, `AuthMethod`. Registered in Bukkit ServicesManager.
- All API types reference `org.bukkit.entity.Player`, so the `api` module is **Paper-only** and
  cannot be shared with Velocity. Velocity gets diagnostics/logging only (no Bukkit events).

## 7. Paper plugin lifecycle

- `SyAuthPlugin.onEnable`: requirements check → config load/validation (fail-closed) → storage
  (`SqliteAccountRepository` + `StorageExecutor`) → hashing → services → listeners/commands →
  status log. `onDisable` closes everything.
- SchedulerAdapter is the only main-thread hop; periodic async tasks already exist (session
  purge, audit flush, throttle purge).
- Reload swaps config/services in place; storage, hashing, privacy, audit need restart.

## 8. Velocity plugin architecture (new)

- New Gradle module `velocity` (`syauth/velocity/...`) — **not** a Bukkit plugin. Dependencies:
  `velocity-api 4.4.1` (compileOnly; verified event packages:
  `event.connection.PostLoginEvent`, `event.player.ServerPreConnectEvent(+ServerResult)`,
  `event.player.PlayerChooseInitialServerEvent`, `event.player.ServerPostConnectEvent`,
  `event.connection.DisconnectEvent`, `event.connection.PluginMessageEvent(+ForwardResult)`),
  plus `core` (shared storage/session services). `api` is NOT used (Bukkit types).
- Manual `META-INF/velocity-plugin.json` (no annotation processor needed) with public constructor
  `(ProxyServer, Logger)`.
- Velocity config `plugins/syauth/config.yml` parsed with snakeyaml shaded+relocated
  (`com.syauth.libs.snakeyaml`) to avoid clashing with Velocity's bundled copy.
- Shaded into `SyAuth-velocity-<version>.jar`: `core` classes, HikariCP, mysql-connector-j,
  snakeyaml (all relocated under `com.syauth.libs.*`).

## 9. Proxy-to-backend communication

Decision (per spec "prioritize a reliable solution without unnecessary infrastructure"):

- **Shared database state is the authoritative channel.** Every component (proxy and all
  backends) reads the same MySQL database through the same `core` services. Correctness of the
  authentication gate, sessions, expiry, and revocation never depends on a message.
- **Plugin messaging is an optional low-latency notification layer** on channel `syauth:v1`:
  - Payload: `version(1B) | type(1B) | timestampMs(8B) | nonce(8B) | accountId(8B) | uuid(16B) |
    expiryMs(8B) | hmacSha256(32B)`.
  - HMAC-SHA256 over the header+body with the shared `network.secret`; constant-time compare.
  - Replay prevention: timestamp must be within ±60 s and each nonce cached (single use).
  - Sender validation: proxy accepts messages only from `ServerConnection` sources (backends);
    backends accept any client-originated message only after HMAC verification (a spoofing
    client cannot produce a valid MAC), and reject stale/duplicate messages.
  - Types: `SESSION_CREATED`, `SESSION_REVOKED`, `SESSION_EXPIRED`.
  - If `network.secret` is empty on either side, messaging is disabled and the system still
    functions through database polling — documented, never silently insecure.
- Redis explicitly out of scope (documented as future extension).

## 10. Session synchronization strategy

- One row per player in `syauth_sessions` (UNIQUE on `player_uuid`): login upserts a new token and
  revokes the previous row; password change revokes all rows for the account; logout revokes the
  row; expiry is computed server-side (`expires_at`).
- Backends validate on join (async, then main-thread hop) and periodically re-validate online
  players (existing 60 s purge task extended); an expired/revoked session transitions the player
  back to unauthenticated and re-presents the auth interface.
- Proxy validates on `PostLogin` and on every `ServerPreConnectEvent` (cached state + async
  revalidation), and immediately updates its cache from HMAC'd messages when enabled.
- Caching on backends: in-memory `AuthStateRegistry` already exists; invalidation is driven by
  DB checks + messages; expiry never depends on local memory alone (§5.4 requirement).

## 11. Dialog API compatibility (investigated)

- `io.papermc.paper.dialog.Dialog` exists in Paper **1.21.7+**. Verified by downloading the
  actual `paper-api` jars: **absent in 1.21.4, 1.21.5, 1.21.6; present in 1.21.7, 1.21.8,
  1.21.9, 1.21.10, 1.21.11** (26.x is the same API lineage; confirmed at runtime by the boot
  matrix which now also asserts dialog API detection).
- Creation API (verified with `javap`): `Dialog.create(Consumer<RegistryBuilderFactory<...>>)`,
  `DialogBase.builder(title).body(...).inputs(...)`, `DialogInput.text(key, label).width(w)
  .maxLength(n).build()`, `DialogType.multiAction(List<ActionButton>).exitAction(...).columns(n)`,
  `ActionButton.create(label, tooltip, width, action)`,
  `DialogAction.customClick(DialogActionCallback, ClickCallback.Options)` → callback
  `accept(DialogResponseView, Audience)`; shown via `Audience.showDialog(DialogLike)`
  (adventure 4.26), closed via `Audience.closeDialog()`.
- Because the build compiles against `paper-api 1.18.2` (upstream AGENTS.md contract: "Do not
  raise this version"), **all Dialog API access is runtime reflection** behind
  `platform-paper/dialog/DialogSupport` with `Class.forName` feature detection. No class is
  loaded on servers without dialogs (1.21.4–1.21.6) — this keeps the core auth system compatible
  while isolating version-specific UI exactly as required.
- Fallback ladder: native dialog → existing chat prompts + `/login` `/register` (unchanged
  `CommandGate`), never a fake dialog. Dialogs disabled → identical to today's behavior.

## 12. Security risks (identified before implementation)

1. **MySQL credentials** never logged; config errors must not echo `password`; pool failures
   fail closed through the existing guard.
2. **SQL injection**: all statements remain `PreparedStatement`-bound in the MySQL repository.
3. **Session hijack**: sessions bind to `uuid` + `account_id`; tokens are 32 random bytes stored
   only as SHA-256 hashes; expiry enforced server-side; offline-mode UUID squatting documented
   as an inherent limitation of offline proxies (mitigated by online-mode Velocity forwarding).
4. **Proxy trust**: proxy is the gate; backends re-verify independently through the shared DB;
   messages are HMAC'd with a shared secret, timestamped, nonced, versioned, and never accepted
   from forged client messages.
5. **Forwarding**: docs mandate Velocity `player-info-forwarding-mode: modern` (or `legacy` only
   with a secret) and never expose the secret; unverified forwarding data is not trusted.
6. **Dialog input**: passwords from dialogs go through `char[]`, are zeroed, never logged, reuse
   `AccountService` + `LoginThrottle` + failed-attempt limits; duplicate submissions blocked by a
   per-player pending guard; cancellation/disconnect-safe.
7. **Migration**: SQLite→MySQL copy is explicit (`/syauth migrate`), read-only on the source,
   requires a confirmed backup flag, logs counts only (never credentials).

## 13. Migration strategy (SQLite → MySQL)

- `/syauth migrate mysql` (permission `syauth.admin`): validates MySQL connectivity, refuses to
  run unless `--backup` confirmation flag given and a backup of `accounts.db` exists (file must
  be newer than X? — simply require the flag + verify DB readable), copies accounts + audit rows
  with `INSERT IGNORE`-style dedupe keyed on `name_lower` (uuid conflicts reported, never
  overwritten), reports row counts, never deletes/overwrites the SQLite file.
- Automatic fallback: if `storage.type` changes to `mysql`, SQLite is left untouched; if MySQL is
  unreachable at startup the plugin fails closed (existing guard).
- Rollback: operator restores `accounts.db` and flips `storage.type` back (documented).

## 14. Testing requirements

- MySQL/MariaDB: install `mariadb-server` (available in this environment, 10.11) and run the
  full repository + session test suites against a real server through the MySQL driver; unit
  tests for config validation, pool settings, migration dedupe logic (with H2-free approach: real
  MariaDB only — no H2 substitute, per spec honesty rule). SQLite suite must stay green.
- Velocity: unit tests for the gate decision logic, HMAC message codec (round-trip, tamper,
  replay, version), config parsing, routing tables (no live proxy in this environment —
  documented honestly as unit-level; live multi-server test documented in MANUAL docs).
- Sessions: creation, validation, expiry, revocation, cross-server reuse (same DB, two service
  instances), password-change/logout invalidation, concurrent login, token hash-only storage.
- Dialogs: unit tests for the reflection mapper with fake interfaces where possible, submission
  guard, disabled/unsupported fallback, plus runtime detection asserted by the boot matrix.
- Regression: entire existing suite (326 tests) must remain green.

## 15. Shared vs platform-specific components

| Component | Shared (`core`) | Paper only | Velocity only |
|---|---|---|---|
| AccountRepository / MySQL+SQLite backends, Hikari wiring | ✅ | | |
| SessionService + SessionRepository (DB sessions, tokens, expiry, revocation) | ✅ | | |
| Password hashing, policy, throttle, audit | ✅ | | |
| StorageExecutor, schema migration/dialects | ✅ | | |
| Session/network messaging codec (HMAC) | ✅ (pure codec + validation) | | |
| Auth state machine, dialogs, Floodgate bridge, commands, API events | | ✅ | |
| Proxy gate, routing, server-switch protection, proxy cache, proxy config | | | ✅ |
| Shared `api` module (Bukkit types) | | ✅ (not used by Velocity) | |

**Rule**: no Bukkit types in `core`; no Velocity types in `core` or `paper`. Module graph:
`velocity → core`, `paper → core + api`, `api → (paper-api, compileOnly)`.

## 16. Implementation stages and acceptance criteria

| Stage | Work | Acceptance | Status |
|---|---|---|---|
| 1 | Architecture review, this plan | Plan complete | [x] |
| 2 | MySQL provider, pooling, repositories, config, migration, tests | SQLite suite green + MariaDB-backed suite green | [ ] |
| 3 | Velocity module, gate, messaging, shared storage | Velocity unit tests green, jar produced | [ ] |
| 4 | Persistent sessions (tokens, expiry, revocation, sync, Floodgate) | Session tests green, admin commands work | [ ] |
| 5 | Dialogs (reflection layer, login/register/status, config, fallback) | Dialog tests green, boot matrix detects dialog API | [ ] |
| 6 | Testing & security review | All suites green incl. regression | [ ] |
| 7 | Docs, README, changelog, CI, commit + push | Docs complete, pushed to fork | [ ] |

### Deviations from the proposal (recorded as decided)

1. Config lives in the existing `storage:` section (`storage.type: sqlite|mysql`,
   `storage.mysql.*`, `storage.sqlite-file` kept for back-compat) instead of a new top-level
   `database:` — follows existing configuration conventions as instructed.
2. `SessionStore` (IP-based, in-memory) is kept for standalone servers; DB sessions are an
   additional layer enabled by `session.share-across-servers: true` (requires
   `session.enabled: true` — validated).
3. Velocity API is 4.4.1 (current stable line); plugin metadata written manually.
4. HikariCP 6.3.0 (Java 11 bytecode) + mysql-connector-j 9.7.0 (Java 8 bytecode), shaded and
   relocated; slf4j-api resolved from the server/proxy runtime (both provide it).
5. Session duration config uses integer minutes (`expiration-minutes`) to match the existing
   `timeout-minutes` convention rather than a `30m` duration string.
6. Dialogs require Paper 1.21.7+; on 1.21.4–1.21.6 the plugin logs one info line and falls back
   to chat prompts (never a fake dialog).

---

## Post-implementation results

(Updated at the end of implementation: completed tasks, actual deviations, test results,
final commit hash.)
