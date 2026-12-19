# SyAuth Configuration Reference

This document describes all configuration settings in `config.yml`, their default values, validation ranges, and reload behavior.

The configuration is located at `plugins/SyAuth/config.yml`. It can be reloaded at runtime using `/syauth reload`. Settings that require a full server restart are noted in the table below and will display a notice if modified during reload.

---

## Configuration Settings

| Key | Default | Allowed Range / Format | Restart Required | Description |
|---|---|---|---|---|
| `config-version` | `5` | Integer (`>= 1`) | No | Specification version for configuration file migration. Configs from version 3 load with a warning and safe defaults for the new `bedrock.*` section. |
| `language` | `en` | Existing language code (`en`, `id`, etc.) | No | Active language code corresponding to `plugins/SyAuth/lang/<lang>.yml`. Falls back to `en` if missing. |
| `auth.login-timeout-seconds` | `60` | `10` to `600` | No | Maximum time in seconds an unauthenticated player has to log in or register before being kicked. |
| `auth.reminder-interval-seconds` | `10` | `2` to `60` (must be `< login-timeout-seconds`) | No | Frequency in seconds between repeated authentication reminder prompts sent to unauthenticated players. |
| `auth.max-failed-attempts` | `5` | `1` to `20` | No | Maximum failed `/login` attempts allowed before the player is disconnected for brute-force prevention. |
| `auth.require-password-confirmation` | `true` | `true` or `false` | No | When enabled, `/register` requires confirming the password as a second argument (`/register <password> <confirm>`). |
| `auth.name-pattern` | `^[A-Za-z0-9_]{3,16}$` | Valid Java Regular Expression | No | Regular expression that username must match upon pre-login. |
| `auth.password.min-length` | `8` | `6` to `64` | No | Minimum allowable length in characters for player passwords. |
| `auth.password.max-length` | `64` | `min-length` to `128` | No | Maximum allowable length in characters for player passwords. |
| `auth.password.blacklist` | `true` | `true` or `false` | No | When enabled, rejects passwords found in the common password blacklist. |
| `auth.password.reject-name-substring` | `true` | `true` or `false` | No | When enabled, rejects passwords containing the player's username as a substring. |
| `auth.extra-allowed-commands` | `[]` | List of string command names | No | Additional commands unauthenticated players are permitted to execute (e.g. `help`, `rules`). |
| `hashing.memory-kib` | `19456` | `>= 8192` (KiB) | **Yes** | Argon2id memory cost in kibibytes (default: 19 MiB). |
| `hashing.iterations` | `2` | `>= 1` | **Yes** | Argon2id time cost (number of iterations over memory). |
| `hashing.parallelism` | `1` | `1` to `16` | **Yes** | Argon2id lanes / degree of parallelism. |
| `hashing.threads` | `0` | `0` to `16` | **Yes** | Dedicated hashing thread pool size. `0` detects available CPU cores automatically. |
| `hashing.queue-size` | `32` | `1` to `1024` | **Yes** | Bounded queue capacity for pending hash jobs before rejecting requests with busy status. |
| `storage.type` | `sqlite` | `sqlite` or `mysql` | **Yes** | Database backend. `mysql` enables the HikariCP-pooled MySQL/MariaDB backend; every account/session operation then uses it. |
| `storage.sqlite-file` | `accounts.db` | Filename without `/`, `\`, or `..` | **Yes** | SQLite database file relative to `plugins/SyAuth/`. |
| `storage.mysql.host` | `localhost` | Non-blank hostname | **Yes** | MySQL/MariaDB host. |
| `storage.mysql.port` | `3306` | `1` to `65535` | **Yes** | MySQL port. |
| `storage.mysql.database` | `syauth` | Non-blank, no `/` | **Yes** | Database/schema name. |
| `storage.mysql.username` | `syauth` | Non-blank | **Yes** | Database user. |
| `storage.mysql.password` | `""` | Any string (never logged) | **Yes** | Database password. Never commit a real value. |
| `storage.mysql.parameters` | `useSSL=false&serverTimezone=UTC` | JDBC parameter list | **Yes** | Extra JDBC parameters; UTF-8 encoding is enforced automatically. |
| `storage.mysql.pool.maximum-pool-size` | `10` | `1` to `64` | **Yes** | HikariCP maximum pool size. |
| `storage.mysql.pool.minimum-idle` | `2` | `0` to maximum | **Yes** | Minimum idle connections. |
| `storage.mysql.pool.connection-timeout` | `5000` | `250` to `120000` ms | **Yes** | Pool wait timeout. |
| `storage.mysql.pool.idle-timeout` | `600000` | `10000` to `3600000` ms | **Yes** | Idle connection retirement. |
| `storage.mysql.pool.max-lifetime` | `1800000` | `30000` to `7200000` ms | **Yes** | Maximum connection lifetime. |
| `privacy.store-ip` | `true` | `true` or `false` | **Yes** | When disabled, IP addresses are omitted from database records (stored as `NULL`). |
| `ip.treat-loopback-as-unusable` | `true` | `true` or `false` | No | When enabled, loopback addresses (`127.0.0.1`, `::1`) yield an unusable IP key. |
| `ip.exempt-addresses` | `[]` | List of string IP addresses | No | IP addresses exempted from IP security rules. |
| `session.enabled` | `false` | `true` or `false` | No | When enabled, restores authenticated state for reconnecting players from the same IP without a password. |
| `session.timeout-minutes` | `10` | `1` to `1440` | No | Validity duration in minutes for the legacy in-memory IP auto-login session counted from player disconnection. |
| `session.share-across-servers` | `false` | `true` or `false` | No | Store sessions in the shared database so they survive server switches and reconnects. Requires `session.enabled`. Use MySQL for multi-server networks. |
| `session.expiration-minutes` | `30` | `1` to `43200` | No | Lifetime of a persistent session from creation. |
| `session.refresh-on-activity` | `false` | `true` or `false` | No | Slide the expiration of a still-valid session while the player is active (expired sessions are never revived). |
| `session.invalidate-on-logout` | `true` | `true` or `false` | No | Revoke the stored session on `/logout`. |
| `session.invalidate-on-password-change` | `true` | `true` or `false` | No | Revoke all sessions of the account when the password changes. |
| `session.invalidate-on-ip-change` | `false` | `true` or `false` | No | Reject a session when the client IP differs. Requires `privacy.store-ip: true`. |
| `session.security.bind-to-uuid` | `true` | must be `true` when sharing sessions | No | Bind sessions to the player UUID. |
| `session.security.use-secure-session-tokens` | `true` | must be `true` when sharing sessions | No | Use cryptographically secure session tokens. |
| `session.security.never-store-plaintext-tokens` | `true` | must be `true` when sharing sessions | No | Only SHA-256 token hashes are persisted. |
| `session.security.prevent-session-replay` | `true` | must be `true` when sharing sessions | No | Timestamp + nonce replay protection for proxy messages. |
| `brute-force.enabled` | `true` | `true` or `false` | No | Enables or disables the multi-scope login failure throttle. |
| `brute-force.window-seconds` | `600` | `10` to `86400` | No | Sliding failure counting window in seconds. |
| `brute-force.backoff-multiplier` | `2.0` | `1.0` to `10.0` | No | Exponential backoff multiplier per escalation. |
| `brute-force.max-lock-seconds` | `3600` | `10` to `604800` | No | Maximum lock duration cap in seconds. |
| `brute-force.name-ip.max-failures` | `5` | `1` to `500` | No | Max failures per name+IP pair before lockout. |
| `brute-force.name-ip.base-lock-seconds` | `60` | `1` to `86400` | No | Base lock duration in seconds for name+IP scope. |
| `brute-force.ip.max-failures` | `15` | `1` to `500` | No | Max failures per IP across all accounts before IP lockout. |
| `brute-force.ip.base-lock-seconds` | `120` | `1` to `86400` | No | Base lock duration in seconds for IP scope. |
| `brute-force.name.max-failures` | `30` | `1` to `500` | No | Max failures per name across all IPs before name lockout. |
| `brute-force.name.base-lock-seconds` | `60` | `1` to `86400` | No | Base lock duration in seconds for name scope. |
| `registration.max-accounts-per-ip` | `3` | `0` to `50` (`0` = unlimited) | No | Maximum number of player accounts allowed to register from a single IP address. Requires `privacy.store-ip: true`. |
| `audit.enabled` | `true` | `true` or `false` | **Yes** | Enables or disables security and admin action audit logging. |
| `audit.retention-days` | `90` | `1` to `3650` | **Yes** | Number of days to retain historical audit records before automated pruning. |
| `anti-bot.enabled` | `true` | `true` or `false` | No | Enables or disables the anti-bot protection subsystem. |
| `anti-bot.mode` | `enforce` | `observe` or `enforce` | No | Operational mode: `observe` (record scores and audits only) or `enforce` (challenge or deny bots). |
| `anti-bot.preset` | `strict` | `light`, `strict`, or `paranoid` | No | Risk engine sensitivity preset governing default score thresholds and flood trigger. |
| `anti-bot.challenge-threshold` | `0` | `>= 0` (`0` = use preset) | No | Custom risk score threshold to trigger captcha challenge. |
| `anti-bot.deny-threshold` | `0` | `>= 0` (`0` = use preset) | No | Custom risk score threshold to immediately deny/kick connection. |
| `anti-bot.allowlist-names` | `[]` | List of player usernames | No | Names exempt from challenges/denials; only effective for registered accounts. |
| `anti-bot.lists.allowlist-file` | `anti-bot/allowlist.txt` | Relative path inside plugin folder | No | Path to CIDR allowlist file (always allowed, bypasses blocklist). |
| `anti-bot.lists.greylist-file` | `anti-bot/greylist.txt` | Relative path inside plugin folder | No | Path to CIDR greylist file (+25 risk points). |
| `anti-bot.lists.blocklist-file` | `anti-bot/blocklist.txt` | Relative path inside plugin folder | No | Path to CIDR blocklist file (immediate denial at pre-login). |
| `anti-bot.join-rate.window-seconds` | `60` | `10` to `600` | No | Sliding window in seconds for tracking per-IP connection attempts. |
| `anti-bot.names.suspicious-patterns` | `[]` | List of valid regex patterns | No | Regular expressions matched against player names (+30 risk points). |
| `anti-bot.names.series-detection` | `true` | `true` or `false` | No | Enables automated bot series name clustering (e.g. `Bot_1`, `Bot_2`). |
| `anti-bot.names.series-window-seconds` | `600` | `10` to `3600` | No | Window in seconds across which distinct names in a series from one IP are counted. |
| `anti-bot.client.brand-check-delay-seconds` | `3` | `1` to `30` | No | Delay in seconds after join before evaluating client brand and locale. |
| `anti-bot.client.blocked-brands` | `[]` | List of client brand names | No | Blocked client brand identifiers (+40 risk points). |
| `anti-bot.challenge.code-length` | `5` | `4` to `8` | No | Length in characters of generated captcha challenge codes. |
| `anti-bot.challenge.ttl-seconds` | `30` | `10` to `120` | No | Validity duration in seconds for captcha challenge codes. |
| `anti-bot.challenge.max-attempts` | `3` | `1` to `10` | No | Maximum wrong captcha submissions before disconnection. |
| `anti-bot.attack-mode.enabled` | `true` | `true` or `false` | No | Enables automated join flood attack mode detection. |
| `anti-bot.attack-mode.trigger-joins-per-10s` | `0` | `>= 0` (`0` = use preset) | No | Global connections in 10s triggering attack mode. |
| `anti-bot.attack-mode.cooldown-seconds` | `120` | `30` to `3600` | No | Cooldown period in seconds below half-threshold before turning off attack mode. |
| `anti-bot.weights` | `{}` | Map of signal code to integer (-100 to 200) | No | Custom risk score points overrides for known signal codes. |
| `bedrock.enabled` | `true` | `true` or `false` | No | Master switch for built-in Bedrock (Floodgate) auto-authentication. |
| `bedrock.auto-register` | `true` | `true` or `false` | No | Automatically create accounts for verified Bedrock players with internally generated credentials. |
| `bedrock.auto-login` | `true` | `true` or `false` | No | Automatically authenticate existing Bedrock accounts on join. |
| `bedrock.require-floodgate` | `true` | must be `true` while Bedrock is enabled | No | Invariant: Bedrock identity is only trusted when verified by Floodgate. |
| `bedrock.identity.use-floodgate-uuid` | `true` | must be `true` while Bedrock is enabled | No | Invariant: the Floodgate UUID is the Bedrock account identity. |
| `bedrock.identity.prevent-name-collision` | `true` | `true` or `false` | No | Disconnect Bedrock players whose username is owned by a different identity instead of letting them into the password flow. |
| `bedrock.security.generate-random-password` | `true` | must be `true` when auto-register is enabled | No | Invariant: auto-registration stores a random internal password hashed with Argon2id. |
| `bedrock.security.never-log-generated-password` | `true` | must be `true` while Bedrock is enabled | No | Invariant: generated credentials are never logged or exposed. |
| `bedrock.security.password-length` | `32` | `16` to `64` (at least `auth.password.min-length`) | No | Length of auto-generated Bedrock passwords. |
| `bedrock.behavior.bypass-password-login` | `true` | `true` or `false` | No | Skip the password flow for verified Bedrock players and run auto-authentication instead. |
| `bedrock.behavior.bypass-login-dialog` | `true` | `true` or `false` | No | Skip anti-bot captcha challenges for verified Bedrock players; when false, Bedrock players follow the full Java flow and are not auto-authenticated. |

Invariants are validated: while `bedrock.enabled: true`, setting `bedrock.require-floodgate`,
`bedrock.identity.use-floodgate-uuid`, or `bedrock.security.never-log-generated-password` to
`false` (or `generate-random-password` to `false` with auto-registration on) is a configuration
error and the plugin fails closed instead of running a weaker identity model.

| `network.shared-secret` | `""` | Empty or at least 16 characters | No | HMAC secret shared with the Velocity proxy for signed `syauth:v1` messages. Empty disables messaging (database polling remains authoritative). Must match on proxy and backends; never commit it. |
| `dialog.enabled` | `true` | `true` or `false` | No | Master switch for native authentication dialogs (Paper 1.21.7+; older versions fall back to chat/commands). |
| `dialog.auto-open` | `true` | `true` or `false` | No | Open the login/registration dialog automatically for unauthenticated players on join. |
| `dialog.reopen-on-failure` | `true` | `true` or `false` | No | Reopen the dialog after a failed authentication attempt. |
| `dialog.show-session-information` | `true` | `true` or `false` | No | Show session expiry in the status dialog. |
| `dialog.login.enabled` | `true` | `true` or `false` | No | Enable the login dialog. |
| `dialog.login.title` | `SyAuth Login` | Non-blank string (`&` colors) | No | Login dialog title. |
| `dialog.login.description` | `Enter your password to access the server.` | Non-blank string | No | Login dialog description. |
| `dialog.register.enabled` | `true` | `true` or `false` | No | Enable the registration dialog. |
| `dialog.register.title` | `SyAuth Registration` | Non-blank string | No | Registration dialog title. |
| `dialog.register.description` | `Create your account to continue.` | Non-blank string | No | Registration dialog description. |
| `dialog.behavior.allow-command-fallback` | `true` | `true` or `false` | No | Keep chat prompts and command authentication available alongside dialogs. |
| `dialog.behavior.close-after-success` | `true` | `true` or `false` | No | Close the dialog after successful authentication. |
| `dialog.behavior.prevent-unauthenticated-interaction` | `true` | `true` or `false` | No | Keep the full interaction restriction while the dialog is shown; `false` allows chat reminders alongside dialogs. Gameplay restrictions are never lifted. |

---

## Reload Behavior

When `/syauth reload` (or `/slogin reload`) is executed by an admin with `syauth.admin`:
1. `config.yml` is parsed and validated against the rules above.
2. If any validation error occurs:
   - The reload is aborted.
   - The previous valid configuration remains active.
   - All validation errors are displayed to the sender in console/chat.
3. If validation succeeds:
   - Language files are refreshed and the new `MessageCatalog` takes effect immediately.
   - Dynamic settings under `auth.*`, `ip.*`, `session.*`, `brute-force.*`, `registration.*`, `anti-bot.*`, `bedrock.*`, `network.*`, and `dialog.*` take effect immediately.
   - The Bedrock status line is re-logged (`Bedrock authentication enabled` / `Floodgate is not installed` / `disabled`).
   - Anti-bot IP list files (`allowlist.txt`, `greylist.txt`, `blocklist.txt`) are atomically re-read from disk.
   - The Bedrock status line is re-logged.
   - If settings under `hashing`, `storage`, `privacy`, or `audit` were changed, a message lists those sections and informs the sender that a server restart is required to apply them.

