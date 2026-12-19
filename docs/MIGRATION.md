# Migration: SwiftLogin → SyAuth

SyAuth is a fork of `omnifyproject/SwiftLogin`. The plugin name, namespace, commands, and
permissions changed; the data format did not.

## Server data migration

1. Stop the server.
2. Move the contents of `plugins/SwiftLogin/` into `plugins/SyAuth/`:
   - `accounts.db` — no schema migration needed; SyAuth runs the existing migration chain on
     first start and adds the Bedrock identity columns (schema version 4) automatically.
   - `config.yml` — loaded as-is; missing `bedrock.*` keys take safe defaults and the
     `config-version` warning is informational only.
   - `lang/`, `anti-bot/` — used unchanged.
3. Start the server. Confirm `SyAuth ... enabled on ...` in the console.

The old `plugins/SwiftLogin/` folder can be archived (not deleted) until you have verified the
new server. Nothing in SyAuth writes to the old path.

## Command migration

| SwiftLogin | SyAuth |
|---|---|
| `/swiftlogin <sub>` | `/syauth <sub>` (aliases `/sya`, `/slogin`) |
| `/register`, `/login`, `/logout`, `/changepassword`, `/unregister`, `/captcha` | unchanged |
| `/slogin` | still works (kept as a legacy alias) |

## Permission migration

| SwiftLogin | SyAuth |
|---|---|
| `swiftlogin.admin` | `syauth.admin` |
| `swiftlogin.bypass.ip-limit` | `syauth.bypass.ip-limit` |

## API migration (third-party plugins)

- `com.swiftlogin.api.SwiftLoginApi` → `com.syauth.api.SyAuthApi`
- `com.swiftlogin.api.SwiftLoginProvider` → `com.syauth.api.SyAuthProvider`
- Event and `AuthMethod` class names are unchanged, in package `com.syauth.api.event`
- New: `SyAuthApi.isBedrockAccount(String)`, `PlayerAuthenticatedEvent.isBedrock()`,
  `AuthMethod.BEDROCK_AUTO_LOGIN`, `AuthMethod.BEDROCK_AUTO_REGISTER`

Because the ServicesManager registration key changed, a plugin compiled against the old API will
not find the provider after the switch; recompile against `com.syauth.api`.

## Internal/developer references

- Java packages: `com.swiftlogin.*` → `com.syauth.*`
- Class renames: `SwiftLoginPlugin` → `SyAuthPlugin`, `SwiftLoginConfig` → `SyAuthConfig`,
  `SwiftLoginApi` → `SyAuthApi`, `SwiftLoginProvider` → `SyAuthProvider`,
  `SwiftLoginApiImpl` → `SyAuthApiImpl`
- Gradle: `rootProject.name = "syauth"`, artifact `SyAuth-<version>.jar`, Bouncy Castle relocated
  to `com.syauth.libs.bouncycastle`
- Storage thread: `swiftlogin-storage` → `syauth-storage`
- Log4j sensitive-command filter now recognizes the `syauth` / `sya` / `slogin` labels

## Preserved from upstream

- Git history and all upstream commits
- `AGENTS.md`, `prompts/`, and the original `swiftlogin-prompts-*.md` documents
- `THIRD-PARTY-NOTICES.md` (SecLists, Bouncy Castle sections are original upstream content)
- All upstream authorship and copyright information

## Known differences

- The plugin folder is `plugins/SyAuth/` (derived from the new plugin name) — this is the only
  breaking change for server operators, handled by the manual move above.
- Schema version 4 adds `uuid` and `platform` columns; an old SyAuth build (schema 3) refuses to
  open the migrated database (`newer than supported version`). Downgrade by restoring a backup.
- `config-version` bumped from 3 to 4 for the `bedrock.*` section.
