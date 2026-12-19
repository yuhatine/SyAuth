# Bedrock Authentication

SyAuth contains built-in Bedrock Xbox authentication. It is not an addon: there is no second
plugin, no separate Bedrock database, and no AuthMe dependency. The feature adapts the behavioral
model of [FloodPass](https://github.com/Dalict/FloodPass) (MIT) to SyAuth's own account, session,
and persistence layers.

## Trust model

| Layer | Responsibility | Trusted by SyAuth? |
|---|---|---|
| Geyser | Translates Bedrock protocol, provides connectivity | No — connectivity only |
| Floodgate | Verifies the Xbox Live login and exposes the Floodgate UUID / player data | **Yes — sole identity authority** |
| Username / Floodgate prefix | Display label only | **Never** |

The only accepted proof that a player is Bedrock is:

- `FloodgateApi.getInstance().isFloodgateId(uuid)` during pre-login (username-pattern bypass), and
- `FloodgateApi.getInstance().isFloodgatePlayer(uuid)` + `getPlayer(uuid)` on join.

A player whose name begins with Floodgate's prefix (default `.`) is still treated as a Java player
unless Floodgate confirms the UUID. A player whose name does *not* start with the prefix is still
recognized as Bedrock if Floodgate confirms the UUID.

## Join flow

1. **Pre-login** (`AsyncPlayerPreLoginEvent`):
   - If Floodgate confirms the connection UUID and `bedrock.enabled` is true, the username pattern
     check is skipped (Floodgate prefixes such as `.` would otherwise fail
     `auth.name-pattern`). Java players are still checked against the pattern, so a Java player
     cannot pre-register a prefixed Bedrock-looking name.
   - When `bedrock.behavior.bypass-login-dialog` is true, the anti-bot risk evaluation is skipped
     for verified Bedrock players (captcha challenges are designed for Java bot floods and would
     false-positive on Geyser clients).
   - IP throttle locks, name reservations, and the registration check still apply.
2. **Join** (`PlayerJoinEvent`, `LOWEST`):
   - The pre-login cache entry is consumed once.
   - If the player is verified Bedrock, Bedrock handling is enabled, and no captcha challenge is
     pending, `BedrockAuthService.handleJoin` takes over; otherwise the normal Java flow runs.
3. **Account work** (storage and hash executors, never on the main thread):
   - Look up the account by **Floodgate UUID first**.
   - Existing account bound to this UUID → record last login → outcome `ExistingAuthenticated`.
   - Otherwise look up by visible name. If any account exists under that name → outcome
     `NameCollision` (never authenticated to it).
   - Otherwise, if `auto-register` is true: generate a 32-character password with `SecureRandom`
     over a 56-character unambiguous alphabet, validate it against `PasswordPolicy`, hash it with
     the standard Argon2id pipeline, store the account with `platform=BEDROCK` and `uuid=<Floodgate
     UUID>`, zero the password array, record login → outcome `AutoRegistered`.
4. **Completion** (back on the main thread via `SchedulerAdapter.runSync`):
   - `ExistingAuthenticated` → `setAuthenticated(player, BEDROCK_AUTO_LOGIN)`, audit
     `BEDROCK_AUTO_LOGIN`, message `bedrock.auto-login`.
   - `AutoRegistered` → `setAuthenticated(player, BEDROCK_AUTO_REGISTER)`, audit
     `BEDROCK_AUTO_REGISTER`, message `bedrock.auto-register`.
   - `NameCollision` → if `identity.prevent-name-collision` is true: audit
     `BEDROCK_NAME_COLLISION`, kick with `bedrock.name-collision`; otherwise fall back to the normal
     password prompt (login only — the name is already taken, so registration cannot succeed).
   - `ExistingNotAutoLoggedIn` / `NotRegistered` → normal prompt flow (`prompt.login` /
     `prompt.register`).
   - `IpLimit` → kick with `register.ip-limit`.
   - `Busy` → kick with `error.busy` (reconnect retries).
   - `Failure` → log a warning, kick with `error.unavailable` (fail closed).

Each join produces exactly one terminal action and at most one `PlayerAuthenticatedEvent`.

## Account identity and collision protection

The account schema (migration 4) adds `uuid TEXT` (unique partial index where not null) and
`platform TEXT` (`JAVA` / `BEDROCK`) to the existing `accounts` table. Legacy rows have both
columns `NULL` and are treated as Java accounts.

Guarantees:

- **Java cannot take over a Bedrock account.** A Java player joining with a Bedrock account's
  visible name must pass the normal password check; the Bedrock account's stored password is a
  random 32-character secret that was never revealed, so the Java player cannot authenticate. If
  the Bedrock account has no Java-side password known to anyone, the Java player cannot register
  either (name exists).
- **Bedrock cannot take over a Java account.** A Floodgate-verified player whose visible name
  matches an existing Java account (or a Bedrock account bound to a different UUID) receives
  `NameCollision` and is never authenticated to it. Auto-registration does not overwrite the row.
- **No automatic merging.** There is no code path that links a Java account to a Bedrock UUID or
  vice versa. Administrators can create linked identities manually only by controlling both
  identities' credentials.
- **Prefix changes.** If Floodgate's `username-prefix` changes, the visible name changes and the
  name lookup will no longer match the old account, but the UUID lookup still finds it and
  authenticates the player to the original account (login is recorded under the original stored
  name). The player's in-memory auth state is keyed by the current visible name, so this works
  transparently. An empty Floodgate prefix means Java and Bedrock players can share visible names;
  collision protection then routes them into the `NameCollision` path instead of merging.
- **Offline-mode servers.** Offline UUIDs are derived from the username and are not trusted for
  Bedrock; the Floodgate UUID is a v2 UUID derived from the verified XUID and is checked through
  Floodgate on every join.

## Authentication events

`PlayerAuthenticatedEvent#getMethod()` returns:

| Method | Meaning |
|---|---|
| `LOGIN` | `/login` password success |
| `REGISTER` | `/register` success |
| `FORCED` | `/syauth forcelogin` |
| `SESSION` | IP-bound session restore |
| `BEDROCK_AUTO_LOGIN` | Verified Bedrock player, existing account |
| `BEDROCK_AUTO_REGISTER` | Verified Bedrock player, newly auto-registered account |

`PlayerAuthenticatedEvent#isBedrock()` is true for the two Bedrock methods. `SyAuthApi#isBedrockAccount(name)`
checks the stored platform asynchronously.

## Configuration

```yaml
bedrock:
  enabled: true
  auto-register: true
  auto-login: true
  require-floodgate: true
  identity:
    use-floodgate-uuid: true
    prevent-name-collision: true
  security:
    generate-random-password: true
    never-log-generated-password: true
    password-length: 32
  behavior:
    bypass-password-login: true
    bypass-login-dialog: true
```

Validated invariants (configuration errors while `bedrock.enabled: true`):

- `require-floodgate` must be `true` — SyAuth has no other Bedrock identity source.
- `identity.use-floodgate-uuid` must be `true`.
- `security.never-log-generated-password` must be `true`.
- `security.generate-random-password` must be `true` when `auto-register` is `true`.
- `security.password-length` must be within 16–64 and at least `auth.password.min-length`.

Behavior flags:

- `behavior.bypass-password-login: false` disables the Bedrock auto-authentication path entirely:
  verified Bedrock players use `/register` and `/login` like Java players.
- `behavior.bypass-login-dialog: false` makes verified Bedrock players run the anti-bot captcha
  flow like Java players; because the captcha path hands control back to the normal prompt flow,
  Bedrock players are not auto-authenticated in that configuration.

## Missing Floodgate

- `plugin.yml` declares `softdepend: [floodgate]`; Floodgate is never a hard dependency.
- `FloodgateBridgeFactory` checks for `org.geysermc.floodgate.api.FloodgateApi` with
  `Class.forName(..., false, ...)` before instantiating `FloodgateApiBridge`; on Java-only servers
  the Floodgate classes are never loaded.
- Without Floodgate: SyAuth loads normally, Java authentication is unchanged, Bedrock
  auto-authentication is disabled, and one warning is logged:
  `Floodgate is not installed. Bedrock auto-authentication is disabled; Java password authentication continues to work normally.`
- Every Floodgate API call is wrapped in `catch (Throwable)` and fails closed to "not a Floodgate
  player".

## What is *not* verified automatically

Automated tests use a fake `FloodgateBridge`; they prove SyAuth's decision logic, not live Floodgate
compatibility. Real end-to-end verification requires Geyser + Floodgate + an actual Bedrock client;
the procedure is documented in [`MANUAL_TESTS.md`](MANUAL_TESTS.md).
