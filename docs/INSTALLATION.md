# Installation

## Requirements

| Component | Requirement |
|---|---|
| Server | Paper 1.21.4 or newer (including Paper 26.x and API-compatible forks such as Purpur) |
| Java runtime | Whatever the server requires: Java 21 for 1.21.x, Java 25 for 26.x |
| Floodgate | Optional. Required only for Bedrock auto-authentication |
| Geyser | Optional. Provides Bedrock connectivity; does **not** verify identity on its own |
| SQLite driver | Provided by Paper (`org.sqlite.JDBC`), verified at startup |

## Fresh install

1. Place `SyAuth-<version>.jar` in the server's `plugins/` directory.
2. Start the server once. SyAuth creates:
   - `plugins/SyAuth/config.yml`
   - `plugins/SyAuth/lang/en.yml`, `plugins/SyAuth/lang/id.yml`
   - `plugins/SyAuth/anti-bot/*.txt`
   - `plugins/SyAuth/accounts.db` (on first enable)
3. Review `config.yml`. Defaults are safe for a standard offline-mode or online-mode server:
   players authenticate with `/register` and `/login`.
4. Restart or run `/syauth reload` after configuration changes.

A healthy Java-only startup log looks like:

```
[SyAuth] Enabling SyAuth v0.1.0-SNAPSHOT
[SyAuth] Runtime requirements OK
[SyAuth] Floodgate is not installed. Bedrock auto-authentication is disabled; Java password authentication continues to work normally.
[SyAuth] SyAuth 0.1.0-SNAPSHOT enabled on 1.21.4-..., Java 21
```

With Floodgate installed (and `bedrock.enabled: true`) the third line becomes:

```
[SyAuth] Bedrock authentication enabled (Floodgate API detected).
```

## Installing Floodgate for Bedrock players

1. Install [Geyser](https://geysermc.org/) so Bedrock clients can connect.
2. Install [Floodgate](https://geysermc.org/wiki/floodgate/) on the same server (or the proxy
   fronting it). Floodgate supplies the Xbox-verified UUID that SyAuth trusts.
3. Keep Floodgate's `key.pem` private and leave `validate-bedrock-login` enabled in Geyser.
4. Restart. No SyAuth configuration change is required — `bedrock.enabled` is `true` by default.
5. Floodgate detection happens when SyAuth enables, so a full server restart (not `/syauth reload`)
   is required if you install Floodgate after SyAuth was already running.

**Important**: Geyser alone is not enough. Without Floodgate, Bedrock players connect with
unverified identities and SyAuth treats them like Java players (password flow). SyAuth never
trusts a username or a Floodgate-style prefix (`.Name`) as proof of Bedrock identity.

## Upgrading from SwiftLogin

The plugin name changed, so Bukkit looks in `plugins/SyAuth/` instead of `plugins/SwiftLogin/`.
Move `accounts.db`, `config.yml`, `lang/`, and `anti-bot/` from the old folder into
`plugins/SyAuth/`. See [`MIGRATION.md`](MIGRATION.md).

## Verifying fail-closed behavior

Set `hashing.memory-kib: 1` and restart: SyAuth logs the validation error and enters fail-closed
guard mode (all logins refused). Restore a valid value to recover. This is intentional — SyAuth
never falls back to allowing players when configuration or dependencies are broken.

## Building from source

```bash
./gradlew build
# artifact: platform-paper/build/libs/SyAuth-<version>.jar
```

The build runs Spotless formatting verification and the full unit/integration test suite.
Requires network access to Maven Central, `repo.papermc.io`, and `repo.opencollab.dev` (Floodgate
API, compile-only).
