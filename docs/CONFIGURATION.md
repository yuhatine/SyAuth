# SyAuth Configuration Reference

This document describes all configuration settings in `config.yml`, their default values, validation ranges, and reload behavior.

The configuration is located at `plugins/SyAuth/config.yml`. It can be reloaded at runtime using `/syauth reload`. Settings that require a full server restart are noted in the table below and will display a notice if modified during reload.

---

## Configuration Settings

| Key | Default | Allowed Range / Format | Restart Required | Description |
|---|---|---|---|---|
| `config-version` | `3` | Integer (`>= 1`) | No | Specification version for configuration file migration. |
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
| `storage.type` | `sqlite` | `sqlite` | **Yes** | Database storage backend type. Currently SQLite is supported. |
| `storage.sqlite-file` | `accounts.db` | Filename without `/`, `\`, or `..` | **Yes** | SQLite database file relative to `plugins/SyAuth/`. |
| `privacy.store-ip` | `true` | `true` or `false` | **Yes** | When disabled, IP addresses are omitted from database records (stored as `NULL`). |
| `ip.treat-loopback-as-unusable` | `true` | `true` or `false` | No | When enabled, loopback addresses (`127.0.0.1`, `::1`) yield an unusable IP key. |
| `ip.exempt-addresses` | `[]` | List of string IP addresses | No | IP addresses exempted from IP security rules. |
| `session.enabled` | `false` | `true` or `false` | No | When enabled, restores authenticated state for reconnecting players from the same IP without a password. |
| `session.timeout-minutes` | `10` | `1` to `1440` | No | Validity duration in minutes for an auto-login session counted from player disconnection. |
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
   - Dynamic settings under `auth.*`, `ip.*`, `session.*`, `brute-force.*`, `registration.*`, and `anti-bot.*` take effect immediately.
   - Anti-bot IP list files (`allowlist.txt`, `greylist.txt`, `blocklist.txt`) are atomically re-read from disk.
   - If settings under `hashing`, `storage`, `privacy`, or `audit` were changed, a message lists those sections and informs the sender that a server restart is required to apply them.

