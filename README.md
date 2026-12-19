# SyAuth

SyAuth is a high-performance authentication and anti-bot plugin for Paper servers, running on
offline-mode and online-mode networks. It is a fork of the SwiftLogin architecture
(`omnifyproject/SwiftLogin`) with a complete rebrand plus three major capabilities:

- **Native Floodgate-verified Bedrock Xbox authentication**
- **MySQL/MariaDB storage and persistent cross-server sessions** (Velocity network ready)
- **Interactive authentication dialogs** (native Minecraft Dialog API where supported)

## Features

- **Argon2id password authentication** with PHC-format storage, zeroed `char[]` password handling,
  a common-password blacklist, and rehash-on-parameter-change.
- **Built-in Bedrock authentication** (requires [Floodgate](https://geysermc.org/)): verified
  Bedrock players are recognized by their Floodgate UUID, registered automatically with internally
  generated credentials, and logged in automatically on every join.
- **Database backend**: embedded SQLite (default) or MySQL/MariaDB via HikariCP pooling — one
  database shared by every server in a network.
- **Persistent cross-server sessions**: authenticate once, play across the network until the
  session expires or is revoked; sessions live in the shared database, not in server memory.
- **Velocity proxy module**: an authentication gate that routes unauthenticated players to the
  auth server, blocks unauthorized server switches, and coordinates sessions through the same
  database (with optional signed plugin messaging).
- **Interactive dialogs**: native login/registration/status dialogs on Paper 1.21.7+ (verified up
  to 26.4), with automatic chat/command fallback on older versions.
- **Anti-bot subsystem**: risk scoring, captcha challenges, join-rate tracking, IP lists, attack
  mode. **Brute-force protection**: multi-scope throttling with lockouts and backoff.
- **Fail-closed by design**: broken storage, hashing, or configuration refuses logins instead of
  allowing them.
- **Public developer API** with authentication, session, and server-switch events.

## Supported Versions

| Platform | Versions | Status |
|---|---|---|
| Paper | 1.21.4 – 1.21.11 | Boot-tested in CI (`Paper Compatibility` workflow) |
| Paper | 26.1 – 26.4 | Boot-tested in CI |
| Velocity | 4.x (Java 25) | Velocity module artifact `SyAuth-velocity-*.jar` |
| Purpur / other Paper forks | API-compatible | Theoretically compatible, untested |
| Spigot / CraftBukkit | Not supported | Plugin refuses to enable |

- One unified Paper JAR, bytecode target 17 (Java 21 for 1.21.x servers, Java 25 for 26.x).
- Native dialogs require Paper 1.21.7+; on 1.21.4–1.21.6 SyAuth uses the chat/command fallback
  (verified in the boot matrix). See [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md).

## Installation

### Standalone server

1. Place `SyAuth-<version>.jar` in `plugins/`.
2. Start once; `config.yml` and language files are created.
3. (Optional) install [Floodgate](https://geysermc.org/wiki/floodgate/) for Bedrock auto-auth.

### Velocity network

1. MySQL database shared by all servers ([setup SQL](docs/NETWORK_SETUP.md)).
2. `SyAuth-velocity-*.jar` in Velocity `plugins/`; `SyAuth-*.jar` on each Paper backend.
3. Both sides configure the same `storage.mysql.*` block and a `network.shared-secret`
   (≥16 characters).
4. Velocity uses modern forwarding with a private secret; see [`docs/VELOCITY.md`](docs/VELOCITY.md).

### Migrating from SwiftLogin or from SQLite

See [`docs/MIGRATION.md`](docs/MIGRATION.md) and [`docs/DATABASE_MIGRATION.md`](docs/DATABASE_MIGRATION.md).

## Bedrock Authentication

`FloodgateApi.isFloodgateId/isFloodgatePlayer` is the **sole** proof of Bedrock identity — usernames
and Floodgate prefixes are never trusted. Verified players auto-register (random 32-char password,
hashed with Argon2id, never logged) and auto-login across servers via the shared session. A username
owned by a different identity is never taken over; see
[`docs/BEDROCK-AUTHENTICATION.md`](docs/BEDROCK-AUTHENTICATION.md). Geyser alone does **not**
provide identity verification — Floodgate is required.

## Commands

Player: `/register`, `/login`, `/logout`, `/changepassword`, `/unregister`, `/captcha`
(`reg`, `l`, `changepass`, `verify`).

Admin (`/syauth`, aliases `/sya`, `/slogin`, permission `syauth.admin`):

| Command | Description |
|---|---|
| `/syauth reload` | Reload config and language catalogs |
| `/syauth info <player>` | Account details incl. platform (Java/Bedrock) |
| `/syauth unregister <player>` | Delete an account |
| `/syauth changepassword <player> <new>` | Force-reset a password |
| `/syauth forcelogin <player>` | Force-authenticate a player |
| `/syauth session <player>` | Session status |
| `/syauth session revoke <player>` | Revoke sessions and unauthenticate |
| `/syauth session revokeall <player>` | Revoke all sessions of an account |
| `/syauth migrate mysql backup-confirmed` | Migrate SQLite data to MySQL |
| `/syauth unlock <player>` / `unlock-ip <ip>` | Clear throttle lockouts |
| `/syauth audit <player> [count]` | Audit log entries |
| `/syauth antibot status\|lockdown\|score ...` | Anti-bot controls |
| `/syauth dialog` | Authentication status dialog (permission `syauth.dialog`) |

## Permissions

| Permission | Default | Description |
|---|---|---|
| `syauth.admin` | op | Administrative commands |
| `syauth.bypass.ip-limit` | false | Bypass per-IP registration limit |
| `syauth.dialog` | true | Open the personal authentication status dialog |

## Configuration

Full reference: [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md). Highlights:

```yaml
storage:
  type: sqlite            # or mysql (HikariCP pool, MySQL 8+/MariaDB)
session:
  enabled: true
  share-across-servers: true   # persistent database sessions
  expiration-minutes: 30
bedrock:
  enabled: true
dialog:
  enabled: true
network:
  shared-secret: ""           # proxy ↔ backend signing (empty = database polling only)
```

Security invariants (e.g. `bedrock.require-floodgate`, `session.security.*` when
`share-across-servers` is on, `storage.mysql` settings) are validated at load; invalid values fail
closed instead of running with a weaker security model.

## Building

Requirements: JDK 21+ for Gradle (toolchains download what each module needs; the Velocity module
compiles with Java 25).

```bash
./gradlew build                    # format check, tests, Paper + Velocity JARs
./gradlew spotlessApply            # apply google-java-format
./scripts/paper-compat-test.sh 26.4 platform-paper/build/libs/SyAuth-*.jar
SYAUTH_TEST_MYSQL_HOST=127.0.0.1 ./gradlew :core:test   # MySQL/MariaDB integration tests
```

Artifacts: `platform-paper/build/libs/SyAuth-*.jar` (Paper) and
`velocity/build/libs/SyAuth-velocity-*.jar` (Velocity).

## Developer API

```java
SyAuthApi api = SyAuthProvider.get();
boolean authenticated = api.isAuthenticated(player);
boolean isBedrock = api.isBedrockAccount("Notch").join();

@EventHandler
public void onAuth(PlayerAuthenticatedEvent event) {
    if (event.isBedrock()) { /* verified via Floodgate */ }
}

@EventHandler
public void onSession(PlayerSessionCreatedEvent event) {
    // cross-server session stored; event.getExpiresAt()
}
```

Events: `PlayerAuthenticatedEvent` (LOGIN, REGISTER, FORCED, SESSION, BEDROCK_AUTO_LOGIN,
BEDROCK_AUTO_REGISTER, CHANGEPASSWORD), `PlayerSessionCreatedEvent`,
`PlayerSessionExpiredEvent`, `PlayerSessionRevokedEvent`, `PlayerUnauthenticatedEvent`,
`PlayerServerSwitchEvent`.

## Documentation

- [Installation](docs/INSTALLATION.md) · [Configuration](docs/CONFIGURATION.md) ·
  [MySQL](docs/MYSQL.md) · [Database migration](docs/DATABASE_MIGRATION.md) ·
  [Sessions](docs/SESSION_SYSTEM.md) · [Velocity](docs/VELOCITY.md) ·
  [Network setup](docs/NETWORK_SETUP.md) · [Bedrock Authentication](docs/BEDROCK-AUTHENTICATION.md) ·
  [Authentication dialogs](docs/AUTHENTICATION_DIALOGS.md) · [Commands](docs/COMMANDS.md) ·
  [Permissions](docs/PERMISSIONS.md) · [API](docs/API.md) · [Architecture](docs/ARCHITECTURE.md) ·
  [Security](docs/SECURITY.md) · [Compatibility](docs/COMPATIBILITY.md) ·
  [Migration](docs/MIGRATION.md) · [Manual Tests](docs/MANUAL_TESTS.md) ·
  [Anti-bot](docs/ANTIBOT.md) · [CHANGELOG](CHANGELOG.md)

## Credits and Licensing

- **Architecture and original implementation**: [SwiftLogin](https://github.com/omnifyproject/SwiftLogin)
  by omnifyproject. SyAuth preserves its structure, security specifications, and contributor history
  in full; see `AGENTS.md` and the git history for the original authorship.
- **Bedrock auto-authentication reference**: [FloodPass](https://github.com/Dalict/FloodPass) by
  Dalict (MIT). SyAuth adapted its Floodgate identity-gate and auto-registration reasoning to its
  own account system; FloodPass's AuthMe integration was not used.
- **Floodgate API**: © GeyserMC, used at compile time only (server provides it).
- Third-party components (SecLists, Bouncy Castle, HikariCP, MySQL Connector/J, snakeyaml) are
  listed in `THIRD-PARTY-NOTICES.md`.

**License**: the upstream SwiftLogin repository does not include a license file. This fork
therefore does not claim a license either. Forking and local study are permitted by GitHub's Terms
of Service, but **redistribution of this derivative requires the original copyright holder's
authorization**. This limitation is tracked in `PLAN.md` §0.