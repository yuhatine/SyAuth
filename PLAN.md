# PLAN.md — SwiftLogin → SyAuth Fork, Rebrand & Bedrock Authentication

Status legend: `[ ]` not started · `[~]` in progress · `[x]` completed · `[!]` blocked / deviation

This document is the required planning artifact for the SyAuth project. It is created **before any
source modification** and updated after implementation to mark completed tasks and document
deviations.

---

## 0. Repository and licensing inspection (Stage 1 findings)

- Upstream: `https://github.com/omnifyproject/SwiftLogin` (default branch `main`,
  head `85d09569f73c1bdb6cdb4ed48e3a0184b07cb4c6` at fork time).
- Fork: `https://github.com/yuhatine/SwiftLogin` — inspected before reuse; its `main` was already
  byte-identical to upstream `main` (`85d0956…`), so it was reused without rewriting history.
- Remotes: `origin` = fork, `upstream` = `omnifyproject/SwiftLogin`. Work happens on branch
  `development`. No push is ever made to `upstream`.
- Authenticated GitHub account: `yuhatine` (gh CLI, `repo` + `workflow` scopes).

### Licensing finding (BLOCKER FOR PUBLIC RELEASE)

- **The upstream SwiftLogin repository contains no `LICENSE` file, no SPDX headers, and GitHub
  reports `licenseInfo: null`.** `AGENTS.md` states the project is "closed-source,
  subscription-based". No copyright line exists in source files either.
- Consequence: the upstream author has granted **no license** to redistribute derivative works.
  Forking and studying code on GitHub is permitted by GitHub's Terms of Service, but publishing a
  rebranded derivative publicly (pushed code, releases) is a redistribution decision that only the
  copyright holder can authorize.
- Per the task's own rule ("If the license is absent or ambiguous, stop redistribution decisions
  and report the issue rather than silently assigning a new license"):
  - **No license file will be added** to the SyAuth repository. We do not invent one.
  - Original authorship, git history, contributor credits, `AGENTS.md`, `THIRD_PARTY_NOTICES.md`
    and all existing notices remain untouched.
  - Local development, commits, tests, and documentation proceed; **the decision to publish the
    fork (public push/release) is escalated to the repository owner** before it happens.
- FloodPass: MIT License, `Copyright (c) 2026 Dalict`. Any adapted logic will carry attribution in
  `THIRD-PARTY-NOTICES.md` and will not be claimed as original SyAuth work.
- Gradle wrapper files carry their own Apache-2.0 headers (kept as-is).

---

## 1. Original repository architecture

Gradle (Kotlin DSL) multi-project build, wrapper-pinned, no Maven:

| Module | Role | Dependencies |
|---|---|---|
| `api` | Public plugin API: `SwiftLoginApi`, `SwiftLoginProvider`, `PlayerAuthenticatedEvent`, `AuthMethod` | `compileOnly` paper-api |
| `core` | Server-independent logic: accounts, sessions, throttle, crypto (Argon2id), storage (SQLite), audit, anti-bot, IP policy. **No Bukkit imports.** | bouncycastle (shaded), sqlite-jdbc (test runtime) |
| `platform-paper` | Bukkit/Paper glue: plugin entry point, listeners, commands, config, messages, scheduler adapter, API impl. | paper-api (compileOnly), log4j-core (compileOnly), shadow |
| (root) | Spotless (google-java-format), toolchain Java 21, `options.release = 17`, `-Xlint:all -Werror`, `run-paper` dev servers | — |

- One unified shadow JAR (`SwiftLogin-<version>.jar`), bouncycastle relocated to
  `com.swiftlogin.libs.bouncycastle`.
- Threading model: main thread = Bukkit API only; single storage executor thread
  (`swiftlogin-storage`); bounded hash executor for Argon2id; `SchedulerAdapter` is the only path
  back to the main thread.
- Auth state is fail-closed: a player with no auth state is unauthenticated (deny by default).
- Auth state is keyed by normalized lowercase player **name** (`NameNormalizer.toKey`), not UUID.
- Accounts table (schema v3): `accounts(name_lower UNIQUE, real_name, password_hash,
  registered_at, registered_ip, last_login_at, last_ip)` + `audit_log`.
- Commands: `/register`, `/login`, `/logout`, `/changepassword`, `/unregister`, `/captcha`,
  `/swiftlogin` (alias `/slogin`).
- CI: single GitHub Actions workflow — JDK 21, `./gradlew build`, upload shadow JAR.

## 2. Existing modules and dependencies

Covered above. Dependency inventory (all pinned, no ranges): paper-api `1.18.2-R0.1-SNAPSHOT`,
JUnit 6.1.3, shadow 9.6.1, spotless 8.10.4, run-paper 3.1.0, sqlite-jdbc 3.53.4.0,
bcprov-jdk18on 1.86, log4j-core 2.17.1. Nothing new will be added at runtime; the only new
dependency is `floodgate-api` as **compileOnly** (server provides it).

## 3. Existing authentication implementation

- `AsyncPlayerPreLoginEvent` (LOWEST): name pattern, IP throttle lock, name reservation,
  async registration check (`AccountService.checkRegistration`), anti-bot risk scoring, then
  `PreLoginCache` entry keyed by UUID.
- `PlayerLoginEvent`: name reservation; fail-closed release on denial.
- `PlayerJoinEvent` (LOWEST, `JoinQuitListener`): consumes pre-login session, tries IP session
  restore (`session.enabled`), otherwise `startSession(...)` + prompt; may start anti-bot captcha.
- `PlayerAuthCoordinator`: transitions, prompts, timeout kick, failed attempts, audit, and event
  dispatch (`PlayerAuthenticatedEvent` with `AuthMethod`).
- Commands call `AccountService` (async futures over storage/hash executors) and then
  `coordinator.setAuthenticated(player, method)`.
- `RestrictionListener` cancels movement/chat/commands/interactions for unauthenticated players;
  `CommandGate` whitelists auth commands.

## 4. Floodgate API integration strategy

- New optional dependency: `org.geysermc:floodgate-api` (2.x), `compileOnly` only; declared in
  `plugin.yml` as `softdepend: [floodgate]` — never a hard `depend`.
- **Isolation pattern**: `FloodgateBridge` (interface, no Floodgate types) ← implemented by
  `FloodgateApiBridge` (only file that imports `org.geysermc.*`, no Floodgate types in signatures,
  only inside method bodies) ← selected by `FloodgateBridgeFactory.create()`, which first checks
  `Bukkit.getPluginManager().getPlugin("floodgate") != null` and
  `Class.forName("org.geysermc.floodgate.api.FloodgateApi")`, catching `Throwable`. If either
  fails, `UnavailableFloodgateBridge` is used (every call returns "not a Bedrock player") and one
  clear warning is logged at startup. No class-loading failures are possible on Java-only servers.
- **Identity authority**: `FloodgateApi.getInstance().isFloodgatePlayer(uuid)` is the *only*
  accepted proof of Bedrock identity (verified by FloodPass analysis: the safe, fail-closed
  primitive). `getPlayer(uuid)` is used only afterwards to read xuid/username for storage. Name
  prefixes are never treated as evidence.
- All Floodgate calls are wrapped in `try/candle (Throwable)` and degrade to "not Bedrock".
- No blocking I/O and no Floodgate calls on async threads that need Bukkit objects: identity is
  resolved on the main thread during `PlayerJoinEvent`, then account work runs on the storage/hash
  executors, and the result returns to the main thread through `SchedulerAdapter.runSync`.
- Folia: the existing architecture is not Folia-enabled (`folia-supported` is not declared and
  `BukkitSchedulerAdapter` is used); SyAuth inherits that status. FloodPass's Folia entity
  scheduler trick is therefore *not* adopted (it would be dead code on non-Folia servers), but
  `docs/COMPATIBILITY.md` documents the limitation.

## 5. FloodPass implementation analysis

Reference repo `Dalict/FloodPass` (MIT, © 2026 Dalict) analyzed in full:

- Detection: `FloodgateApi.getInstance().isFloodgatePlayer(UUID)` post-join at `PlayerJoinEvent`
  MONITOR + delayed task (default 20 ticks); `isFloodgateId(UUID)` pre-login. Both wrapped in
  `catch (Throwable)` → fail closed to "not Bedrock".
- Auto flow: `authMe.isRegistered(name)` → `forceLogin(player)`, else if enabled
  → `forceRegister(player, randomPassword(len), true)`; password from `SecureRandom` over a
  56-char unambiguous alphabet, length 32 default, never logged/displayed.
- Identity: opaque Floodgate UUID; names never trusted. Prefix read from Floodgate's
  `username-prefix` config (default `.`) only for the premium-name-conflict packet rewrite.
- Anti-squatting: name-check bypass only re-allows *genuine* Floodgate UUIDs so a Java player
  cannot pre-register a prefixed name and be walked into `forceLogin` — the exact takeover vector
  we must avoid too.
- Missing dependency: hard `depend: [floodgate, AuthMe]` in plugin.yml (Bukkit-enforced), plus
  defensive `getPlugin()` checks in `onEnable`.
- AuthMe-specific parts (`BedrockListener` AuthMe calls, `PreJoinDialogBypass`,
  `AuthMeNickname*`) are **not** copied — SyAuth has its own account system. Generic parts
  adapted: Floodgate identity gate, delayed join processing, SecureRandom password generation,
  collision/takeover reasoning, config validation style.

## 6. SyAuth rebranding strategy

- Gradle `rootProject.name = "syauth"`; shadow artifact `SyAuth-<version>.jar`;
  relocation `com.syauth.libs.bouncycastle`.
- Java packages: `com.swiftlogin.*` → `com.syauth.*` (full, consistent migration).
  Class renames: `SwiftLoginPlugin`→`SyAuthPlugin`, `SwiftLoginConfig`→`SyAuthConfig`,
  `SwiftLoginApi`→`SyAuthApi`, `SwiftLoginProvider`→`SyAuthProvider`,
  `SwiftLoginApiImpl`→`SyAuthApiImpl`.
- `plugin.yml`: `name: SyAuth`, `main: com.syauth.platform.paper.SyAuthPlugin`,
  admin command `syauth` with aliases `sya`, `slogin` (legacy), permissions `syauth.admin`,
  `syauth.bypass.ip-limit`.
- Data folder becomes `plugins/SyAuth/` (Bukkit derives it from plugin name);
  `docs/MIGRATION.md` documents moving `accounts.db`, `config.yml`, `lang/`.
- Messages/lang (`en`, `id`), README, docs, CI workflow, artifact names, storage thread name
  (`syauth-storage`), default messages all rebranded.
- Player-facing auth commands (`/register`, `/login`, `/logout`, `/changepassword`,
  `/unregister`, `/captcha`) are **unchanged** — they are the player-facing contract.
- **Not** rebranded (kept intact): git history, `AGENTS.md`, `prompts/`, `swiftlogin-prompts-*`,
  upstream attribution in docs, third-party notices, Gradle wrapper headers.
- Migration path for third-party integrators (documented in `docs/MIGRATION.md`):
  `SwiftLoginApi`→`SyAuthApi`, `SwiftLoginProvider`→`SyAuthProvider`, event class and `AuthMethod`
  constants keep their names, permission nodes change (`swiftlogin.*`→`syauth.*`), command label
  changes (`/swiftlogin`→`/syauth`, `/slogin` retained as alias).

## 7. Licensing and attribution strategy

- Preserve `THIRD_PARTY_NOTICES.md` (SecLists, Bouncy Castle) and add FloodPass (MIT) and
  Floodgate API attributions; create `THIRD-PARTY-NOTICES.md` per spec naming SwiftLogin
  (unlicensed upstream), FloodPass, Floodgate API, and libraries.
- Preserve original copyright/authorship: no copyright lines exist upstream to rewrite; commit
  history and `AGENTS.md` untouched.
- **No license is assigned to SyAuth** — see §0 blocker. Release/publication waits for the owner.
- `docs/MIGRATION.md` and README "Credits" section attribute SwiftLogin architecture and FloodPass
  reference implementation.

## 8. Paper API compatibility strategy

- Keep compiling against `paper-api 1.18.2-R0.1-SNAPSHOT` with `options.release = 17` and
  `api-version: '1.18'` (upstream's deliberate "lowest-API" contract; guarantees no API newer than
  1.18.2 slips in, which is what makes one jar load on 1.21.4 → 26.4).
- No NMS, no reobfuscation involved (API-only plugin), so Paper's 26.1+ retirement of the legacy
  plugin reobfuscation workflow does not affect us; Mojang-mapped/unmapped output is irrelevant
  because no server internals are referenced. Documented in `docs/COMPATIBILITY.md`.
- Runtime is provided by the server: Java 17–20 (≤1.20.4), Java 21 (1.20.5–1.21.x), Java 25
  (26.1+). One artifact, no version-specific code paths.
- Target matrix: **Paper 1.21.4** (minimum), 1.21.5–1.21.11 (intermediate), **26.1, 26.2, 26.3,
  26.4** (latest); Purpur noted as "theoretically compatible, API-compatible fork, untested".
- CI: `build` job (format + unit tests + shadow JAR) plus a `compatibility` matrix job that boots
  a real Paper server per version with the built jar and asserts a clean enable
  (`Done (...)! For help, type "help"` + plugin enabled line + absence of `SEVERE`). Versions that
  are not booted are documented as *theoretically compatible, untested* — support is never claimed
  without a test.

## 9. Security considerations

Baseline inherited from SwiftLogin (unchanged): Argon2id PHC hashing, `char[]` passwords zeroed
after use, passwords never logged (Log4j filter), PreparedStatements only, fail-closed guard,
deny-by-default auth state, brute-force throttle, audit log.

New Bedrock-specific controls:

1. Floodgate UUID is the sole Bedrock identity; usernames/prefixes are never evidence.
2. Accounts gain `uuid` + `platform` columns (schema migration 4). Lookup for auto-login is by
   **UUID first**; name lookup is used only to *detect collisions*, never to grant access.
3. Collision policy: if an account exists under the joining name but its `uuid` differs (or is
   absent → legacy Java account), the Bedrock player is **never** authenticated to it:
   `identity.prevent-name-collision: true` (default) → kick with a clear message + audit entry;
   `false` → fall back to the normal password flow (login only; registration remains impossible
   because the name is taken). No automatic account merging, ever.
4. Auto-registration generates a 32-char `SecureRandom` password (unambiguous alphabet), hashed
   with existing Argon2id pipeline, zeroed immediately, never logged or exposed
   (`security.never-log-generated-password: true` is enforced as `true` by config validation).
5. Required-true invariants: `identity.use-floodgate-uuid`, `security.generate-random-password`,
   `security.necever-log-generated-password`, `bedrock.require-floodgate` must all be `true` when
   `bedrock.enabled` — disabling any is a config error (fail-closed config validation), because
   weaker settings would undermine verified identity.
6. Duplicate-auth prevention: Bedrock join handling consumes the pre-login session exactly once
   and short-circuits the normal prompt flow; `AuthStateRegistry` transitions and
   `PlayerAuthenticatedEvent` are dispatched exactly once per join (single `setAuthenticated`).
7. Registration race: `inFlightNames` guard + `ON CONFLICT DO NOTHING` insert path reused for
   auto-registration.
8. Anti-bot challenge and IP session restore are skipped for verified Bedrock players (identity
   is stronger than an IP-keyed session; captcha would be a false positive on Geyser clients).
9. Fail-closed: storage/hash failure during Bedrock auto-auth → kick with
   `error.unavailable`, never "allow".

## 10. Testing strategy

- Unit (JUnit 5, existing style — `java.lang.reflect.Proxy` fakes, no new mocking framework):
  - `core`: `BedrockAccountServiceTest` (auto-login by UUID, auto-registration with random
    password + hash verification, collision (Java-owned name), UUID-owned-different-name,
    duplicate prevention, auto-register disabled, busy/failure outcomes),
    `SecureRandomPasswordGeneratorTest` (length, alphabet, no plaintext leaks, uniqueness),
    extended `SqliteAccountRepositoryTest` (migration 4, `findByUuid`, null uuid legacy rows).
  - `platform-paper`: `FloodgateBridgeFactoryTest` (missing plugin/class → unavailable bridge,
    no exception), `BedrockAuthServiceTest` (decision matrix: auto-login/auto-register/collision/
    disabled/no-identity → correct coordinator transitions, events, kicks, exactly-once),
    `JoinQuitListener` extended test (Bedrock short-circuit consumes pre-login session; Java path
    unchanged), `ConfigLoaderTest` extensions (defaults + every invalid `bedrock.*` value),
    `SensitiveCommandMatcherTest`/`CommandGateTest` for `syauth:` prefixes.
- Regression: the entire existing test suite must pass unchanged in behavior (Java register,
  login, logout, password change, unregister, admin commands, sessions, reload, API) — rebrand
  renames only types/packages, not semantics.
- Integration: `SqliteAccountRepositoryTest` already uses a real SQLite file; Bedrock tests reuse
  the real repository + real HashService where practical, with a fake `FloodgateBridge`.
- **Honesty rule**: mocked/fake Floodgate tests prove *our* logic, not live Floodgate
  compatibility. Real Bedrock-client verification requires a manual environment (Geyser +
  Floodgate + real Bedrock client) and is specified in `docs/MANUAL_TESTS.md`; results are only
  claimed for what was actually executed.

## 11. CI/CD and release strategy

- Update `.github/workflows/build.yml`: JDK 21 setup (bytecode 17 target), `./gradlew build`
  (includes spotless check + unit tests), upload `SyAuth-*.jar`.
- Add `.github/workflows/compatibility.yml`: matrix over Paper 1.21.4, 1.21.9, 1.21.11, 26.1,
  26.2, 26.3, 26.4 — downloads the Paper server jar, installs the built plugin, boots offline-mode
  server headless, asserts clean enable, uploads server logs as artifacts on failure.
  Java runtime per matrix entry (21 for ≤1.21.x, 25 for 26.x).
- Dependency verification: Gradle dependency locking/pinning is already enforced by exact versions
  in `libs.versions.toml`; build log reviewed for unexpected resolutions.
- **No automatic GitHub Releases** during development (per spec). Release requires: passing checks,
  completed docs, and — because of the license blocker (§0) — explicit owner authorization.
- Secrets: none stored; no tokens in logs; workflow uses default `GITHUB_TOKEN` only.

## 12. Implementation stages and acceptance criteria

| Stage | Work | Acceptance criteria | Status |
|---|---|---|---|
| 1 | Fork, remotes, architecture/FloodPass/license inspection, this plan | Plan reviewed; `origin`/`upstream` correct; `development` branch exists | [x] |
| 2 | Rebrand (packages, metadata, commands, permissions, messages, docs, artifacts) preserving attribution | `./gradlew build` green; jar named `SyAuth-*`; `/syauth` + `/sya` work; original history/credits intact | [x] |
| 3 | Floodgate bridge + verified Bedrock detection + auto-register/auto-login + collision protection + events + optional dependency handling | New unit tests green; missing-Floodgate path green; Java flow regression green | [x] |
| 4 | Compatibility + security review (matrix build, concurrency/session audit, regression) | CI matrix runs; regression suite green; no main-thread blocking I/O introduced | [x] (local boot matrix passed; GitHub Actions run pending push) |
| 5 | Docs (`docs/*`, README, CHANGELOG, THIRD-PARTY-NOTICES), CI finalize, commit + push to fork | All listed docs exist; commits follow suggested messages; push to `origin` only (pending license decision, see §0) | [x] (pushed after explicit owner authorization of the §0 redistribution decision) |

### Identified architectural problems (before implementation)

1. **No license (blocker, §0)** — redistribution cannot be authorized by us.
2. Auth state keyed by *name* while Bedrock identity is keyed by *UUID* → the account table must
   carry `uuid`+`platform`, and every Bedrock decision must be UUID-first (§9.2–9.3).
3. `JoinQuitListener` runs at `LOWEST` and unconditionally consumes the pre-login session and
   starts the prompt flow → Bedrock handling must be inserted *inside* that single consumption
   point, not as a second listener, otherwise the session is consumed twice or kicks with
   `error.session-lost`.
4. Anti-bot captcha would false-positive on Geyser clients → verified Bedrock players skip the
   challenge (§9.8).
5. `plugin.yml` must gain `softdepend: [floodgate]` and command/permission renames must stay in
   sync with `SensitiveCommandMatcher`, `CommandGate`, `AdminTabCompleter`.
6. `config-version` bump to 4 with backward-compatible defaults so existing `config.yml` files
   keep loading (warning only, per existing `ConfigLoader` behavior).
7. Paper 26.x needs Java 25 to run servers; CI matrix must select the right JDK per version.
8. Password length config: auto-generated passwords must satisfy `PasswordPolicy`
   (min length, blacklist, name-substring, repeated-char) → generator default 32 ≥ min 64 bounds
   checked; blacklist rejection of a 32-char random string is effectively impossible but the
   register path still handles rejection fail-closed (retry once, then kick).

---

## Post-implementation status (updated after Stage 5)

### Completed

- [x] Repository setup: authenticated as `yuhatine`; fork `yuhatine/SwiftLogin` inspected (identical to
      upstream `main` @ `85d0956`) and reused; `origin` = fork, `upstream` = omnifyproject; branch
      `development`; upstream history untouched.
- [x] Rebranded packages, classes, artifacts, plugin metadata, commands, permissions, messages, docs,
      and CI references (commits `9aaec05`, `e8bcdab`).
- [x] Bedrock core in `core`: schema migration 4 (`uuid`, `platform`), `AccountService.bedrockAuthenticate`,
      `BedrockPasswordGenerator`, `BedrockAuthOutcome`, audit types, API `AuthMethod`/events additions
      (commit `67e3640`).
- [x] Floodgate platform integration: `FloodgateBridge` abstraction, class-isolated
      `FloodgateApiBridge`, optional-dependency factory, `BedrockAuthService`, listener wiring,
      `bedrock.*` configuration + validation, `softdepend: [floodgate]` (commit `a8d008d`).
- [x] Tests: 326 total tests passing (204 core, 122 platform-paper), including all new Bedrock
      unit/integration tests and the full SwiftLogin regression suite (commit `d8015fc` and later).
- [x] Compatibility verification: `scripts/paper-compat-test.sh` booted real Paper servers for
      1.21.4, 1.21.9, 1.21.11 (Java 25 local), 26.1.2, 26.2, 26.3, 26.4 (Java 25) — all PASS with
      the single Floodgate-absence warning and no fail-closed guard.
- [x] Security review: offline-player guard added in `completeJoin`; password arrays zeroed and
      never logged; UUID-first identity; no main-thread DB/hash I/O; anti-bot bypass limited to
      Floodgate-verified players.
- [x] Documentation set (README, PLAN, CHANGELOG, THIRD-PARTY-NOTICES, all `docs/*.md` listed in the
      task), CI workflows `build.yml` + `compatibility.yml`.

### Deviations and noted limitations

1. **License blocker (resolved by owner decision)** — upstream has no license; no license was added.
   The owner explicitly authorized pushing the derivative to the fork `yuhatine/SwiftLogin`; no
   GitHub release is created. Redistribution beyond the owner's fork still requires the original
   copyright holder's authorization (§0).
2. **AGENTS.md commit rule** — upstream agent rules say "do not run git commit or git push"; the
   task prompt explicitly required meaningful commits on the fork. The prompt was followed for
   local commits; nothing is pushed to upstream.
3. **Config semantics** — the proposed `bedrock:` block was adapted: `security.password-length`
   added (16–64, default 32, must be ≥ `auth.password.min-length`); `bypass-password-login` is the
   master switch for the Bedrock auto-auth path and `bypass-login-dialog` additionally skips the
   anti-bot captcha — when either is `false`, verified Bedrock players use the full Java flow.
4. **`THIRD_PARTY_NOTICES.md` → `THIRD-PARTY-NOTICES.md`** — renamed to match the required file
   name; build script updated.
5. **Schema/config version bumps** — database schema 3 → 4; `config-version` 3 → 4 (v3 configs load
   with a warning and Bedrock defaults).
6. **Floodgate version** — pinned `org.geysermc.floodgate:api:2.2.4-SNAPSHOT` (verified available on
   `repo.opencollab.dev/main`, API methods `isFloodgatePlayer`, `isFloodgateId`, `getPlayer`,
   `getPlayerPrefix` verified with `javap`). Compile-only; not bundled.
7. **Folia** — not enabled (inherited limitation); FloodPass's Folia reflection was not adopted.
8. **Live Bedrock verification not executed** — no Geyser/Floodgate/Bedrock client in this
   environment. Automated tests use a fake `FloodgateBridge`; real-client steps are documented in
   `docs/MANUAL_TESTS.md` §21. No live-Floodgate compatibility is claimed.
9. **CI not executed on GitHub yet** — workflows are committed locally; local boot verification
   used Java 25 for every Paper version. The CI matrix additionally exercises Java 21 for 1.21.x.
   Intermediate 1.21.x versions (1.21.5–1.21.8, 1.21.10) were not booted and are documented as
   theoretically compatible.
10. **Legacy `bin/` directories** — stale Eclipse build outputs committed upstream (old
    `com.swiftlogin` class files) were left untouched rather than deleted, to avoid discarding
    upstream content. They are not part of the Gradle build.
11. **Public push** — executed after the owner's explicit authorization of the redistribution
    decision from §0 (the fork is under the owner's own account). `development` was pushed to
    `origin`; `upstream` was never pushed to.

