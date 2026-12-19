# Security decisions

These decisions are fixed. A task may not weaken them. If one looks wrong, stop and report instead of changing it.

## Password hashing

- Algorithm: Argon2id, version 0x13, through Bouncy Castle's lightweight API (`Argon2BytesGenerator`). Not the JNA-based `argon2-jvm`: native libraries break across platforms.
- Default parameters: memory 19456 KiB (19 MiB), iterations 2, parallelism 1, salt 16 random bytes (`SecureRandom`), output 32 bytes. These match the OWASP minimum recommendation for Argon2id. They are configurable, with floors enforced in config validation: memory >= 8192 KiB, iterations >= 1, parallelism >= 1.
- Stored format: PHC string, `$argon2id$v=19$m=<kib>,t=<iter>,p=<par>$<salt-b64>$<hash-b64>`, base64 without padding. The parameters live inside the string so they can change without a schema change.
- Verification recomputes the hash with the parameters read from the stored string and compares with `MessageDigest.isEqual` (constant time). A malformed stored string makes verification return false. It never throws to the caller.
- After a successful login, if the stored parameters differ from the configured ones, rehash and store the new hash. A failure of this rehash must not fail the login.
- No pepper in v1.
- Password rules (config): min length 8, max length 64 (hard ceiling 128), no whitespace (command arguments are split on spaces), not equal to the player name (case-insensitive). A common-password blacklist is added in stage 2.
- Passwords are `char[]` from the command handler downward and are overwritten with zeros in a `finally` block after hashing or verification. Strings received from Bukkit's command API cannot be wiped; that limit is accepted, but do not create further copies.

## Command secrecy

- The server logs player commands. `/login secret` must never reach the console or `latest.log`. A Log4j2 filter attached to the root logger drops those lines (task 1.6). The matching logic is a pure function with unit tests.
- Password commands return no tab-completion suggestions.

## Identity and sessions

- Accounts are keyed by lower-cased name (see ARCHITECTURE.md).
- A second connection using a name that is already online or reserved is refused. The existing player is never kicked by the newcomer. Vanilla would kick the existing player; on an offline-mode server that lets anyone throw a victim off the server just by joining with their name.
- Name check happens twice: in `AsyncPlayerPreLoginEvent` (early, cheap) and in `PlayerLoginEvent` on the main thread (authoritative, closes the race between two simultaneous connections).
- Name format (config): default `^[A-Za-z0-9_]{3,16}$`.

## Unauthenticated players

Everything not explicitly allowed is blocked. Allowed before login: head rotation, the login/register commands (and their aliases), receiving messages. Everything else is cancelled. Unauthenticated players take no damage and are not targeted by mobs. The restriction listener cancels at `EventPriority.LOWEST` so that other plugins see the event as already cancelled.

## Failure behavior

- Storage unreachable, timeout, or unexpected exception during pre-login: refuse the connection with a generic message.
- Storage failure during `/login` or `/register`: tell the player to try again later, keep them unauthenticated.
- Hash queue full: tell the player the server is busy, keep them unauthenticated.
- Invalid config or failed initialization: the plugin stays enabled and installs a guard that refuses every login with a generic message until the problem is fixed (task 0.5). A disabled auth plugin on an offline-mode server means everyone can join as anyone, so "disabled" is not an acceptable failure state.

## Brute force (stage 1 minimum, stage 2 full)

- Stage 1: kick after N wrong passwords on one connection (default 5). Only one auth command per name in flight at a time.
- Stage 2: per-name and per-IP lockout with backoff, persisted audit log.

## Privacy

- `last_ip` and `registered_ip` are stored only when `privacy.store-ip` is true (default true). When false, store NULL.
- Logs contain player names and events, never passwords, hashes or full command lines of auth commands.

## Admin

- Permission `syauth.admin` (default: op) guards every admin subcommand.
- Admin password changes follow the same hashing path as player changes.

## Stage 2: sessions and IP rules

- Sessions are disabled by default (`session.enabled: false`).
- When enabled, sessions are bound strictly to the player name key and the usable IP key derived from the connecting address. They expire after `session.timeout-minutes` counted from disconnection.
- Sessions exist entirely in memory; a server restart immediately invalidates all active sessions.
- Invalidation occurs automatically on `/logout`, `/changepassword` (own), `/unregister` (own), and on administrator `changepassword`, `unregister`, and `forcelogin` commands.
- Security limitation on shared IPs: anyone sharing the same IP address (e.g. shared Wi-Fi, school LAN, carrier NAT) can reconnect under an account without a password during the session window. Server owners should only enable sessions if this risk is acceptable for their player base.
- IP Policy & Loopback: By default (`ip.treat-loopback-as-unusable: true`), loopback addresses (`127.0.0.1`, `::1`), any-local, and multicast addresses yield an empty ("unusable") IP key. This prevents all players on servers behind unconfigured proxies or tunnels from sharing a single IP key.
- IPv6 prefix aggregation: IPv6 addresses are grouped into their `/64` network prefix (`v6:<first four 16-bit groups>`). Rotating interface identifiers within the same subnet does not bypass IP-based policies or establish separate sessions.

## Stage 2: brute-force throttle and lockouts

- Three Scopes:
  1. `NAME_IP`: Failures for a specific player name from a specific IP key. Protects against targeted attacks while isolating the lockout to that specific connection pair.
  2. `IP`: Failures from one IP key across all names. Mitigates password-spraying attacks where an attacker attempts common passwords across many accounts.
  3. `NAME`: Failures for a specific player name across all IPs. Mitigates distributed credential stuffing against a single high-value target.
- Name-lock Trade-off: A distributed attacker can lock a player's name across all IPs for a duration. This is an unavoidable trade-off when protecting against botnets. Administrators can immediately clear this state via `/syauth unlock <player>` or `/syauth unlock-ip <ip>`.
- Exponential Backoff: Lock durations escalate as `min(base * multiplier^lockCount, max-lock-seconds)`, capping repeat offenders up to `max-lock-seconds`.
- Unusable IP Handling: When connecting from an unusable IP address (such as loopback or exempt IPs), the IP and NAME_IP scopes are skipped, and NAME_IP thresholds are applied to the player name alone.
- Fail-Open Capacity Limit: Each scope map is capped at 100,000 entries in memory. If capacity is exhausted after purging expired records, new keys fail open (`check` returns `Allowed`) and a rate-limited warning is logged at most once per minute to safeguard server availability.
- Volatile State: All throttle counters and lockout durations reside purely in memory and are discarded upon server restart.

## Stage 2: accounts per IP limit

- The registration limit counts exact stored IP addresses (`registered_ip`).
- Atomic Insertion: Check and insert are performed in a single SQL statement (`INSERT INTO accounts ... SELECT ... WHERE NOT EXISTS (name) AND (SELECT COUNT(*) FROM accounts WHERE registered_ip = ?) < ?`), preventing race conditions from concurrent registrations exceeding the configured cap.
- IPv6 Rotation Limitation: Because counting uses the exact address text, an IPv6 user who can rotate interface addresses within a `/64` prefix can register additional accounts. This is a known limitation of exact address counting that will be enhanced in subsequent stages.
- Existing Accounts: Accounts registered prior to schema migration 2 retain whatever `registered_ip` was originally stored (or `NULL` if `privacy.store-ip` was disabled).

### Stage 2: Password blacklist and complexity policy

Existing accounts are not re-checked against updated password policies or the blacklist until a password change occurs. The policy deliberately avoids artificial character composition rules (such as requiring uppercase letters, digits, or symbols) because empirical security research (e.g., NIST SP 800-63B) shows composition rules encourage predictable patterns (like capitalizing the first letter and appending an exclamation mark) without increasing entropy. Instead, length minimums, checking against the top 10,000 common passwords, username substring rejection, and single repeated character rejection effectively eliminate weak and easily brute-forced passwords without degrading user experience.

## Stage 2: Audit log and security forensics

- **Logged Events**: Security and administrative events are logged: account registration, successful and failed logins, logouts, password changes, account deletions (`UNREGISTER`), session restorations, throttle lockouts (with scope), pre-login refusals (with reason codes: `invalid-name`, `duplicate`, `ip-locked`, `unavailable`), per-IP registration limit rejections, forced logins, and all administrator command executions (recording the admin username and subcommand in detail, with target player in `name_lower`).
- **Data Minimization & IP Privacy**: IP addresses stored in the audit log strictly follow `privacy.store-ip`. If IP persistence is disabled, all audit records store `NULL` for the IP address. Passwords, hashes, and raw command arguments are NEVER logged or stored in audit details.
- **Retention**: Audit logs are retained by default for 90 days (`audit.retention-days: 90`). Expired records are automatically pruned once after startup and every 24 hours thereafter on the storage executor thread.
- **Non-blocking Buffer & Flood Handling**: The audit subsystem uses a bounded in-memory queue (capacity: 10,000 events). Event recording is non-blocking and never throws exceptions. Under traffic spikes or database saturation, the oldest events are dropped to prevent memory exhaustion, with rate-limited warnings logged at most once per minute. Write failures to SQLite are logged and dropped without impacting player logins or server performance.
- **Forensic Purpose**: The audit log exists solely as historical evidence and forensic records for server owners and administrators. It is strictly append-only and is never queried or used to make runtime authentication decisions.

## Stage 3: anti-bot

- **Hard Authentication Invariant**: No anti-bot outcome or evaluation can ever authenticate a player. An `ALLOW` decision, an allowlist match, or a successfully completed challenge code only means "no extra obstacle" is placed before the player. A player is authenticated strictly through the password verification flow or a valid, unexpired session token. Anti-bot code is strictly forbidden from invoking any method that sets `AUTHENTICATED`.
- **Fail Closed / Fail to Challenge**: Any unexpected exception during risk evaluation immediately produces a `CHALLENGE` decision (escalated to `DENY` during active attack mode), never an `ALLOW`. A failure while loading or parsing a list file keeps the previous list intact in memory and logs a warning; at first load failure it defaults to an empty set.
- **Allowlist Ownership Protection**: Usernames specified in `anti-bot.allowlist-names` take effect **only** when an account has already been registered for that name. This prevents an attacker from joining with an allowlisted name before the legitimate owner has registered it to bypass bot checks.
- **Blocklist Precedence**: An IP matching `anti-bot/blocklist.txt` immediately results in a `DENY` decision, regardless of calculated risk score or name allowlists. An entry in `anti-bot/allowlist.txt` takes precedence over the blocklist because the IP allowlist is explicitly curated by the server administrator.
- **Challenge Code Secrecy and Data Minimization**: Challenge codes and raw player inputs are never written to server logs, console logs, or audit records. Audit detail strings contain only fixed, predetermined signal codes and decision names.




## Bedrock identity and account takeover prevention (SyAuth)

- **Sole identity authority**: `FloodgateApi.isFloodgateId/isFloodgatePlayer` on the connection UUID.
  A name prefix (default `.`) is never evidence of Bedrock identity; a Java player can never be
  treated as Bedrock because their name looks prefixed, and a Bedrock player without a Floodgate
  confirmation is always treated as Java.
- **Schema 4 identity columns**: accounts carry `uuid` and `platform` (`JAVA`/`BEDROCK`). The
  Bedrock auto-login lookup is UUID-first; the name lookup exists only to detect collisions.
- **No takeover in either direction**: an existing name owned by a different identity produces
  `NameCollision` — the joining player is never authenticated to that account and, with
  `prevent-name-collision: true` (default), is disconnected with a clear message. Accounts are
  never merged automatically because usernames match.
- **Generated credentials**: auto-registration produces a 32-character `SecureRandom` password over
  a 56-character unambiguous alphabet, validated by `PasswordPolicy`, hashed with the standard
  Argon2id pipeline, zeroed immediately after use, and never logged or exposed. The
  `never-log-generated-password` invariant is enforced as a configuration error if disabled.
- **Fail-closed**: storage/hash failures during Bedrock auto-authentication disconnect the player
  (`error.unavailable`); the outcome types cannot produce an "allow" fallback.
- **Anti-bot bypass is bounded**: the username-pattern and captcha bypasses apply only while
  Floodgate confirms the identity and `bedrock.enabled` is true; they never widen the Java path.
  IP throttle locks, name reservations, and per-IP registration limits still apply to Bedrock
  players.
- **Auditability**: `BEDROCK_AUTO_LOGIN`, `BEDROCK_AUTO_REGISTER`, and `BEDROCK_NAME_COLLISION`
  audit events record the name key, IP, and `bedrock-uuid=<uuid>` detail.

## Sessions, proxy trust and dialogs (SyAuth Stage 3)

- **Session tokens**: 32 bytes of `SecureRandom` output, stored only as SHA-256 hashes. Plaintext
  never reaches the database, logs, chat, or exception messages. Sessions bind to `player_uuid`;
  names are never used as session identity. Expiry is enforced server-side; an expired session is
  never silently extended (`refresh-on-activity` only slides a still-valid session).
- **Revocation**: logout, password change (self or admin), and `/syauth session revoke*` revoke
  sessions. Online players are revalidated from the database every 60 s, so a revocation on another
  server takes effect without trusting local memory.
- **Proxy trust**: Velocity is the gatekeeper for routing but never the sole authority for
  authentication — backends re-verify sessions through the shared database. Proxy messages on
  `syauth:v1` are HMAC-SHA256-signed with a shared secret, timestamped (±60 s), nonced with
  single-use replay protection, and versioned; the proxy accepts them only from backend
  connections and drops client-originated messages unconditionally. A player cannot forge a
  session notification.
- **Network secret hygiene**: `network.shared-secret` (≥16 chars, identical everywhere) and the
  Velocity forwarding secret are treated like database passwords; they are never logged, echoed in
  errors, or committed.
- **Dialogs**: submissions use the same `AccountService` pipeline as commands (policy, throttle,
  Argon2id, audit). Password strings become `char[]`, are zeroed, and are never logged. Dialog
  actions are one-shot (`ClickCallback` uses=1) with a server-side in-flight guard, so duplicate
  submissions cannot bypass rate limits. Unauthenticated gameplay restrictions are never lifted by
  dialog configuration.
- **MySQL**: least-privilege dedicated database user, PreparedStatement-only SQL, connection pool
  bounded by `connection-timeout`, startup connectivity check with fail-closed guard on failure.
  Database failures can only result in refused logins, never in an unauthenticated grant.

## Known limitations (SyAuth Bedrock)

- Bedrock manual verification: live Bedrock-client compatibility requires Geyser + Floodgate + a
  real Bedrock device and is not covered by automated tests (see `MANUAL_TESTS.md` §21).
- Java/Bedrock name sharing with an empty Floodgate prefix: collision protection routes such joins
  into the disconnect/prompt path; it cannot make the two players share one account by design.
- Offline-mode proxies: UUIDs are name-derived, so a name-squatter could inherit another player's
  session. Use online-mode + modern forwarding (see `NETWORK_SETUP.md` §6).
- Live Bedrock-client and native-dialog verification require real clients/devices and are covered
  by `MANUAL_TESTS.md`, not by automated tests.
