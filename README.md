# SyAuth

SyAuth is a high-performance authentication and anti-bot plugin for Paper servers, running on
offline-mode and online-mode networks. It is a fork of the SwiftLogin architecture
(`omnifyproject/SwiftLogin`) with a complete rebrand plus a new headline feature: **native
Floodgate-verified Bedrock Xbox authentication built directly into the plugin**.

## Features

- **Argon2id password authentication** with PHC-format storage, zeroed `char[]` password handling,
  a common-password blacklist, and rehash-on-parameter-change.
- **Built-in Bedrock authentication** (requires [Floodgate](https://geysermc.org/)):
  verified Bedrock players are recognized by their Floodgate UUID, registered automatically with
  internally generated credentials, and logged in automatically on every join — no password
  prompt, no separate Bedrock plugin, no separate database.
- **Collision protection**: Java and Bedrock accounts with the same visible username can never
  take over each other. Floodgate's UUID is the only Bedrock identity anchor.
- **Anti-bot subsystem**: risk scoring, captcha challenges, join-rate tracking, IP allow/block lists,
  and automated attack mode.
- **Brute-force protection**: multi-scope throttling (name, IP, name+IP) with lockouts and backoff.
- **Session auto-login** bound to player IP (optional).
- **Audit log** of security and administrative events in SQLite.
- **Fail-closed by design**: broken storage, hashing, or configuration refuses logins instead of
  allowing them.
- **Public developer API** with authentication events and authentication-method metadata.

## Supported Versions

| Platform | Versions | Status |
|---|---|---|
| Paper | 1.21.4 – 1.21.11 | Boot-tested in CI (`Paper Compatibility` workflow) |
| Paper | 26.1 – 26.4 | Boot-tested in CI |
| Purpur and other Paper forks | API-compatible, same caveats | Theoretically compatible, untested |
| Spigot / CraftBukkit | Not supported (plugin refuses to enable) | — |

- One unified JAR, bytecode target 17.
- Server Java runtime: Java 21 for 1.21.x, Java 25 for 26.x. SyAuth compiles against the Paper 1.18.2
  API deliberately so no newer API can slip in — see [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md)
  for tested-vs-theoretical distinctions.

## Installation

1. Build or download `SyAuth-<version>.jar`.
2. Place it in `plugins/`.
3. (Optional, for Bedrock) install **Floodgate** (and Geyser for connectivity). SyAuth detects
   Floodgate at startup and logs either the enable line or a single warning.
4. Start the server. `plugins/SyAuth/config.yml` and language files are created automatically.

### Dependencies

| Dependency | Type | Purpose |
|---|---|---|
| Paper (or Paper fork) ≥ 1.21.4 | required | Server platform |
| Floodgate 2.x | optional (`softdepend`) | Bedrock identity verification; without it, Java authentication works normally and Bedrock auto-authentication is disabled |
| Geyser | not required by SyAuth | Provides Bedrock *connectivity*; **Geyser alone does not verify identity** — only Floodgate does |
| SQLite driver | provided by Paper | Account storage (Paper ships it; checked at startup) |

## Bedrock Authentication

See [`docs/BEDROCK-AUTHENTICATION.md`](docs/BEDROCK-AUTHENTICATION.md) for the full design.
Summary of the behavior:

- `FloodgateApi.isFloodgatePlayer/isFloodgateId` is the sole proof of Bedrock identity. Usernames
  and Floodgate prefixes are never trusted.
- Verified Bedrock player with an existing account → automatically logged in
  (`AuthMethod.BEDROCK_AUTO_LOGIN`).
- Verified Bedrock player without an account → automatically registered with a 32-character
  `SecureRandom` password hashed with the standard Argon2id pipeline and never logged or shown
  (`AuthMethod.BEDROCK_AUTO_REGISTER`).
- A username owned by a *different* identity (typically a Java account) → the Bedrock player is
  disconnected with a clear message; accounts are never merged or overwritten.
- Floodgate missing → SyAuth still loads, Java authentication is unchanged, one warning is logged.

## Commands

### Player commands

| Command | Alias | Description |
|---|---|---|
| `/register <password> [confirm]` | `/reg` | Register a new account |
| `/login <password>` | `/l` | Log in to an existing account |
| `/logout` | — | Log out of the current session |
| `/changepassword <old> <new>` | `/changepass` | Change your password |
| `/unregister <password>` | — | Delete your account |
| `/captcha [code]` | `/verify` | Complete an anti-bot verification challenge |

### Administrator commands (`/syauth`, aliases `/sya`, legacy `/slogin`)

| Command | Description |
|---|---|
| `/syauth reload` | Reload configuration and language catalogs without dropping sessions |
| `/syauth info <player>` | Inspect registration, last login, IP, and platform (Java/Bedrock) |
| `/syauth unregister <player>` | Delete an account |
| `/syauth changepassword <player> <new>` | Force-reset a password |
| `/syauth forcelogin <player>` | Force-authenticate an online player |
| `/syauth unlock <player>` / `/syauth unlock-ip <ip>` | Clear throttle lockouts |
| `/syauth audit <player> [count]` | View audit log entries |
| `/syauth antibot status\|lockdown\|score ...` | Anti-bot controls |

## Permissions

| Permission | Default | Description |
|---|---|---|
| `syauth.admin` | op | Administrative commands |
| `syauth.bypass.ip-limit` | false | Bypass the per-IP registration limit |

## Configuration

All settings are documented in [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md). The Bedrock
section looks like:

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

Security invariants (`require-floodgate`, `use-floodgate-uuid`, `never-log-generated-password`, and
`generate-random-password` while auto-registering) are **validated**: setting them to `false` is a
configuration error and the plugin fails closed rather than running with a weaker identity model.

## Building

Requirements: JDK 21+ (Gradle toolchain downloads what it needs).

```bash
./gradlew build            # format check, unit tests, shadow JAR
./gradlew spotlessApply    # apply google-java-format
./gradlew run121 run26     # start local dev servers with the built jar
./scripts/paper-compat-test.sh 1.21.4 platform-paper/build/libs/SyAuth-*.jar
```

The artifact is `platform-paper/build/libs/SyAuth-<version>.jar` (single unified JAR, Bouncy Castle
relocated under `com.syauth.libs.bouncycastle`).

## Developer API

```java
SyAuthApi api = SyAuthProvider.get(); // or via Bukkit ServicesManager
boolean authenticated = api.isAuthenticated(player);
boolean isBedrock = api.isBedrockAccount("Notch").join();

@EventHandler
public void onAuth(PlayerAuthenticatedEvent event) {
    AuthMethod method = event.getMethod();
    // LOGIN, REGISTER, FORCED, SESSION, BEDROCK_AUTO_LOGIN, BEDROCK_AUTO_REGISTER
    if (event.isBedrock()) {
        // player authenticated through Floodgate verification
    }
}
```

Migration notes for SwiftLogin integrators: [`docs/MIGRATION.md`](docs/MIGRATION.md).

## Documentation

- [Installation](docs/INSTALLATION.md) · [Configuration](docs/CONFIGURATION.md) ·
  [Bedrock Authentication](docs/BEDROCK-AUTHENTICATION.md) · [Commands](docs/COMMANDS.md) ·
  [Permissions](docs/PERMISSIONS.md) · [API](docs/API.md) · [Architecture](docs/ARCHITECTURE.md) ·
  [Security](docs/SECURITY.md) · [Compatibility](docs/COMPATIBILITY.md) ·
  [Migration](docs/MIGRATION.md) · [Manual Tests](docs/MANUAL_TESTS.md) ·
  [Anti-bot](docs/ANTIBOT.md) · [CHANGELOG](CHANGELOG.md)

## Credits and Licensing

- **Architecture and original implementation**: [SwiftLogin](https://github.com/omnifyproject/SwiftLogin)
  by omnifyproject. SyAuth preserves its structure, security specifications, and contributor history
  in full; see `AGENTS.md` and the git history for the original authorship.
- **Bedrock auto-authentication reference**: [FloodPass](https://github.com/Dalict/FloodPass) by
  Dalict (MIT). SyAuth adapted its Floodgate identity-gate and auto-registration reasoning to
  SyAuth's own account system; FloodPass's AuthMe integration was not used. Attribution is in
  `THIRD-PARTY-NOTICES.md`.
- **Floodgate API**: © GeyserMC / OpenCollab, used at compile time only (server provides it).
- Third-party components (SecLists password list, Bouncy Castle) are listed in
  `THIRD-PARTY-NOTICES.md`.

**License**: the upstream SwiftLogin repository does not include a license file. This fork
therefore does not claim a license either. Forking and local study are permitted by GitHub's Terms
of Service, but **redistribution of this derivative (public releases, hosting) requires the
original copyright holder's authorization**. This limitation is tracked in `PLAN.md` §0 and must be
resolved by the repository owner before any public release.
