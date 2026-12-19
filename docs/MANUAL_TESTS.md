# SyAuth Manual Verification Test Suite

This document provides a manual test checklist for verifying SyAuth with real Minecraft clients on Paper servers (1.18.2, 1.21.11, and 26.x).

---

## Test Environment Setup
- Test servers available via Gradle targets:
  - `.\gradlew.bat :platform-paper:run118` (Paper 1.18.2)
  - `.\gradlew.bat :platform-paper:run121` (Paper 1.21.11)
  - `.\gradlew.bat :platform-paper:run26` (Paper 26.x / latest)
- Ensure the server starts with default `config.yml` and language files.

---

## Checklist

### 1. Registration Flow & Validation
- [ ] **1.1 Register without Confirmation (when disabled)**
  - *Setup*: Set `auth.require-password-confirmation: false` and run `/syauth reload`.
  - *Steps*: Join as a new player `PlayerOne`. Execute `/register MyPassword123`.
  - *Expected*: Registration succeeds; player transitions to authenticated state and can move/chat freely.
- [ ] **1.2 Register with Confirmation (when enabled)**
  - *Setup*: Set `auth.require-password-confirmation: true` and run `/syauth reload`.
  - *Steps*: Join as a new player `PlayerTwo`. Execute `/register MyPassword123 MyPassword123`.
  - *Expected*: Success message displayed; player is authenticated.
- [ ] **1.3 Register Password Mismatch**
  - *Steps*: Execute `/register PassWord123 DifferentPass123`.
  - *Expected*: Registration rejected with error message saying passwords do not match.
- [ ] **1.4 Password Too Short**
  - *Steps*: Execute `/register 123 123` (length < 8).
  - *Expected*: Registration rejected with error stating minimum password length is 8 characters.
- [ ] **1.5 Password Containing Whitespace**
  - *Steps*: Execute `/register "pass word" "pass word"`.
  - *Expected*: Registration rejected with error stating passwords must not contain whitespace.
- [ ] **1.6 Password Equal to Username**
  - *Steps*: Log in as `Steve` and execute `/register Steve Steve`.
  - *Expected*: Registration rejected with error stating password cannot be identical to username.

---

### 2. Login Flow & Security Controls
- [ ] **2.1 Correct Password Login**
  - *Steps*: Disconnect and reconnect as registered player `PlayerTwo`. Execute `/login MyPassword123`.
  - *Expected*: Login succeeds; restrictions are lifted immediately.
- [ ] **2.2 Wrong Password Lockout (Brute Force Protection)**
  - *Steps*: Reconnect as `PlayerTwo`. Enter incorrect password `/login WrongPass` 5 times in succession.
  - *Expected*: On the 5th failed attempt, the player is kicked with message `auth.too-many-attempts`.
- [ ] **2.3 Voluntary Logout**
  - *Steps*: While authenticated, execute `/logout`.
  - *Expected*: Player state changes to unauthenticated; restrictions are re-applied; prompted to log in. Log in again with `/login MyPassword123` to verify restoration of authenticated state.

---

### 3. Case Insensitivity & Identity Resolution
- [ ] **3.1 Username Casing Persistence**
  - *Steps*: Register player as `Steve`. Disconnect. Join with client named `steve` or `STEVE`.
  - *Expected*: Server prompts for `/login` (not `/register`). Entering the password registered by `Steve` logs the player in successfully.

---

### 4. Connection Concurrency & Name Reservation
- [ ] **4.1 Duplicate Connection Refusal**
  - *Steps*: Connect client A with username `OnlinePlayer`. While client A is online, attempt to connect client B with the same username `OnlinePlayer` (or `onlineplayer`).
  - *Expected*: Client B connection is refused with `error.already-online`. Client A remains online and undisturbed.

---

### 5. Name Validation Patterns
- [ ] **5.1 Disallowed Characters or Length**
  - *Steps*: Attempt to connect with an invalid username, e.g. `Bad$Name` or `AB` (length < 3).
  - *Expected*: Connection refused during pre-login with `error.invalid-name`.

---

### 6. Session Timeout & Reminders
- [ ] **6.1 Login Timeout Enforcement**
  - *Steps*: Join as an unauthenticated player and remain idle without entering credentials.
  - *Expected*: Periodic reminder messages (`prompt.login` or `prompt.register`) appear every 10 seconds. After 60 seconds (or configured `login-timeout-seconds`), player is disconnected with `auth.timeout`.

---

### 7. Unauthenticated Restrictions Matrix
- [ ] **7.1 Movement**: Attempt to walk, jump, or fall -> position is cancelled (player snaps back). Head pitch/yaw rotation is allowed.
- [ ] **7.2 Chat**: Send chat messages -> message cancelled, player receives reminder (throttled to at most once per 3s).
- [ ] **7.3 Commands**: Execute unauthorized commands (e.g. `/help`, `/gamemode creative`) -> command cancelled; allowed commands (`/login`, `/register`, etc.) execute normally.
- [ ] **7.4 Block Interactions**: Attempt to break blocks, place blocks, or use buckets -> cancelled.
- [ ] **7.5 Entity & World Interactions**: Right-click chests, doors, NPCs, armor stands, or shears -> cancelled.
- [ ] **7.6 Inventory Operations**: Open inventory, click/drag items, swap hands (`F`), or drop items (`Q`) -> cancelled.
- [ ] **7.7 Pickup & Consumption**: Walk over dropped items or eat food -> cancelled.
- [ ] **7.8 Vehicles & Beds**: Right-click boats/minecarts/beds -> cancelled.
- [ ] **7.9 Combat & Damage**: Unauthenticated player cannot deal damage, cannot take damage from environmental sources or mobs, and mobs do not target the player. Hunger bar does not deplete.

---

### 8. Log Confidentiality (Zero Password Leakage)
- [ ] **8.1 Console & File Log Secrecy**
  - *Steps*: Execute the following commands in game:
    - `/register SecretP@ss123 SecretP@ss123`
    - `/login SecretP@ss123`
    - `/changepassword SecretP@ss123 NewSecret456`
    - `/syauth changepassword PlayerOne AdminAssigned999`
    - `/slogin changepassword PlayerOne AdminAssigned999`
    - `/unregister NewSecret456`
  - *Expected*: Inspect server console and `logs/latest.log`. None of the passwords appear anywhere in the logs. Command log filter silences vanilla `issued server command` lines for sensitive authentication commands.

---

### 9. Credential Modification & Unregistration
- [ ] **9.1 Password Change**
  - *Steps*: Authenticated player runs `/changepassword OldPass NewPass`. Reconnect and log in with `NewPass`.
  - *Expected*: Login with `NewPass` succeeds; login with `OldPass` fails.
- [ ] **9.2 Self Unregistration**
  - *Steps*: Authenticated player runs `/unregister CurrentPass`.
  - *Expected*: Account is deleted from database; player state transitions to `UNAUTHENTICATED_NEW` and receives registration prompt. Player can immediately register anew.

---

### 10. Fail-Closed Resilience (Storage & Config Outages)
- [ ] **10.1 Database Access Failure**
  - *Steps*: Stop server. Mark `plugins/SyAuth/accounts.db` as read-only (`attrib +r accounts.db` or file permissions). Start server and attempt to join.
  - *Expected*: Pre-login lookup or connection fails closed; player is disconnected with `error.unavailable`. No exception spam in console. Restore permissions afterwards.
- [ ] **10.2 Broken Configuration**
  - *Steps*: Edit `config.yml` with invalid values (e.g. `auth.login-timeout-seconds: 999999`). Restart server.
  - *Expected*: Plugin installs `FailClosedGuard`, logs severe configuration validation errors, and denies all player connections with unavailable notice.

---

### 11. Safe Reload Handling
- [ ] **11.1 Online Players Kick on Reload**
  - *Steps*: Have players connected online. Execute `/reload` or restart the plugin.
  - *Expected*: All online players are disconnected with message `error.reload` to prevent session desynchronization.

---

### 12. Hashing Performance & TPS Stability
- [ ] **12.1 Concurrent Hash Load**
  - *Steps*: Using a load testing tool or 20 concurrent clients, simultaneously issue `/login <password>`.
  - *Expected*: Server TPS remains steady (does not dip below 19.5 TPS). Main thread is not blocked because Argon2id runs in the dedicated bounded thread pool. If queue saturates, surplus requests safely receive `error.busy`.

---

### 13. Public API Integration
- [ ] **13.1 Third-Party Plugin Query**
  - *Steps*: Call `SyAuthProvider.get().isAuthenticated(player)` or `Bukkit.getServicesManager().load(SyAuthApi.class).isAuthenticated(player)` from another plugin before and after `/login`.
  - *Expected*: Returns `false` before authentication and `true` immediately after. `PlayerAuthenticatedEvent` is caught by registered listeners with the expected `AuthMethod`.

---

# Stage 2: Account Security Verification

### 14. IP Policy and Auto-Login Sessions (Task 2.1)
- [ ] **14.1 Reconnect Inside Session Window (LAN Address)**
  - *Setup*: Enable sessions in `config.yml` (`session.enabled: true`, `session.timeout-minutes: 5`) and reload with `/syauth reload`. Note: Test connections MUST be made via the server machine's LAN address (e.g. `192.168.x.x`), because loopback (`127.0.0.1` / `localhost`) is treated as unusable by default and will not create sessions.
  - *Steps*: Connect via LAN address as registered player `Steve`, log in with `/login <password>`, then disconnect. Reconnect within 5 minutes.
  - *Expected*: No login prompt is shown. `session.restored` message ("Welcome back! Session restored automatically.") is displayed. Player is authenticated immediately with `AuthMethod.SESSION`.
- [ ] **14.2 Reconnect After Session Window Expired**
  - *Steps*: Disconnect and wait longer than 5 minutes (or advance clock). Reconnect.
  - *Expected*: Session has expired. Standard `/login <password>` prompt appears; restrictions are enforced.
- [ ] **14.3 Logout Invalidation**
  - *Steps*: While authenticated, execute `/logout`, then disconnect and reconnect immediately.
  - *Expected*: Session was invalidated by `/logout`. Player receives login prompt and is not auto-logged in.
- [ ] **14.4 Password Change Invalidation**
  - *Steps*: Authenticated player runs `/changepassword <old> <new>`. Disconnect and reconnect immediately.
  - *Expected*: Session was invalidated by password change. Player receives login prompt.
- [ ] **14.5 Loopback Address Unusable (Localhost)**
  - *Setup*: With `ip.treat-loopback-as-unusable: true` (default), connect client to `127.0.0.1` or `localhost`.
  - *Steps*: Log in as `Steve`, disconnect, and reconnect immediately.
  - *Expected*: Auto-login session is NOT restored because loopback produces an unusable IP key. Player receives normal `/login` prompt.

---

### 15. Brute-Force Throttle & Lockouts (Task 2.2)
- [ ] **15.1 Wrong Passwords Lockout & Timer Display**
  - *Setup*: Ensure `brute-force.enabled: true`, `name-ip.max-failures: 5`, `base-lock-seconds: 60`. Connect client via LAN address (e.g. `192.168.x.x`).
  - *Steps*: Attempt `/login wrongpassword` 5 times in succession.
  - *Expected*: After 5 failed attempts, client is kicked (Stage 1 connection limit). Upon reconnecting and typing `/login wrongpassword` (or `/changepassword`), the response is `auth.locked` ("Too many failed login attempts. Try again in {time}."). No database access or argon2id hashing occurs on locked attempts (no server CPU spikes). After the lock expires (e.g. 60s), login is allowed again.
- [ ] **15.2 Admin Unlock Command**
  - *Steps*: While player `Steve` is locked out, run console or admin command `/syauth unlock Steve`.
  - *Expected*: Admin sees confirmation `admin.unlock-success`. Player `Steve` can immediately attempt `/login` without receiving the lock message.
- [ ] **15.3 Admin Unlock IP Command**
  - *Steps*: While an IP is locked out, run `/syauth unlock-ip <ip>` (e.g. `192.168.1.50`).
  - *Expected*: Admin sees confirmation `admin.unlock-ip-success`. Any players locked under that IP key are immediately unlocked. If an invalid IP string is provided, `admin.invalid-ip` is displayed without any exception in console.
- [ ] **15.4 Cross-IP Lockout Isolation (Owner Protection)**
  - *Steps*: Connect Client A from IP `192.168.1.100` and intentionally fail 5 times for player name `Steve`, triggering a `NAME_IP` lockout on that IP. Concurrently, connect Client B (the real owner) from IP `192.168.1.101` as `Steve`.
  - *Expected*: Client B on IP `192.168.1.101` is NOT locked out by Client A's failures and can successfully log in with the correct password.

---

### 16. Accounts-per-IP Limit (Task 2.3)
- [ ] **16.1 Registration Limit Reached on LAN Address**
  - *Setup*: In `config.yml`, set `registration.max-accounts-per-ip: 3`. Connect via LAN address (e.g. `192.168.1.50`).
  - *Steps*: Register three distinct accounts: `/register AccOne P@ssword123 P@ssword123`, `/register AccTwo P@ssword123 P@ssword123`, `/register AccThree P@ssword123 P@ssword123`. Then attempt to register a fourth account `/register AccFour P@ssword123 P@ssword123`.
  - *Expected*: The fourth registration is rejected with `register.ip-limit` ("Maximum number of registered accounts (3) reached for this IP address.").
- [ ] **16.2 Localhost Connection Bypasses Limit**
  - *Setup*: With `ip.treat-loopback-as-unusable: true`, connect via `127.0.0.1` or `localhost`.
  - *Steps*: Register four accounts in succession.
  - *Expected*: All four accounts register successfully because loopback addresses yield an unusable IP key, bypassing the per-IP limit.
- [ ] **16.3 Permission Bypass (`syauth.bypass.ip-limit`)**
  - *Steps*: Grant a player or group permission `syauth.bypass.ip-limit` and attempt to register from an address that has already hit the limit.
  - *Expected*: Registration succeeds without receiving the `register.ip-limit` rejection.

---

### 17. Password Blacklist and Complexity Policy (Task 2.4)
- [ ] **17.1 Common Blacklisted Password Rejection**
  - *Steps*: Attempt to register with a common dictionary password: `/register password123 password123` (or `/register 12345678 12345678`).
  - *Expected*: Registration is rejected with message `password.common` ("This password is too common and is not secure.").
- [ ] **17.2 Username Substring Rejection**
  - *Steps*: Connect as player `SteveCraft` and attempt `/register mySteveCraft123 mySteveCraft123`.
  - *Expected*: Registration is rejected with message `password.contains-name` ("Password cannot contain your username.").
- [ ] **17.3 Repeated Character Rejection**
  - *Steps*: Attempt `/register aaaaaaaa aaaaaaaa` (or `/register 11111111 11111111`).
  - *Expected*: Registration is rejected with message `password.repeated-char` ("Password cannot consist of a single repeated character.").
- [ ] **17.4 Strong Password Accepted**
  - *Steps*: Attempt `/register K9#mP$2vL8!x K9#mP$2vL8!x`.
  - *Expected*: Registration succeeds immediately with `auth.register-success` and restrictions are lifted.

---

### 18. Audit Log and Forensics (Task 2.5)
- [ ] **18.1 Activity Audit Trail Verification**
  - *Steps*: As player `Alice`, perform the following actions in sequence:
    1. Register with a secure password (`/register AliceSecurePass1! AliceSecurePass1!`).
    2. Disconnect and reconnect. Attempt `/login WrongPass123` (produces `LOGIN_FAILURE`).
    3. Successfully log in with `/login AliceSecurePass1!` (produces `LOGIN_SUCCESS`).
    4. Change password with `/changepassword AliceSecurePass1! AliceNewPass99!` (produces `PASSWORD_CHANGED`).
    5. Trigger a lockout by attempting 5 wrong logins (produces `LOCKOUT`).
  - *Verification*: As an operator or administrator with `syauth.admin`, execute `/syauth audit Alice 10` (or `/slogin audit Alice`).
  - *Expected*: All events appear in reverse chronological order (newest first) formatted with UTC timestamps (`yyyy-MM-dd HH:mm:ss`), event type name (`LOCKOUT`, `PASSWORD_CHANGED`, `LOGIN_SUCCESS`, `LOGIN_FAILURE`, `REGISTER`), client IP address (if `privacy.store-ip: true`), and detail code.
- [ ] **18.2 Password Privacy Verification (Zero Leakage)**
  - *Steps*: Inspect the console and chat output from the `/syauth audit Alice` command run above.
  - *Expected*: Absolutely NO password or password fragment appears in the audit output.
  - *Deep Inspection*: Stop the server and inspect the SQLite database file (`plugins/SyAuth/accounts.db`) using a hex editor, strings utility, or text search for the plain passwords used (`AliceSecurePass1!`, `AliceNewPass99!`, `WrongPass123`).
  - *Expected*: The passwords are completely absent from `accounts.db` (only Argon2id hashes in `accounts.password_hash` exist).

---

# Stage 3: Anti-Bot Verification

### 19. Heuristics, Scoring & Captcha Challenges (Tasks 3.1 - 3.3)
- [ ] **19.1 Observe Mode Heuristics & Scoring Inspection (Task 3.2)**
  - *Setup*: Set `anti-bot.mode: observe` in `config.yml` and run `/syauth reload`. Test connections must use the server machine's LAN address (e.g. `192.168.x.x`), not `localhost`/`127.0.0.1`.
  - *Steps*: Connect a client named `Bot_123`.
  - *Expected*: The player connects normally without any challenge prompt or obstacle. Registration/login prompts work as usual. Run admin command `/syauth antibot score Bot_123`. The admin sees the latest recorded risk score, decision (`CHALLENGE` or `DENY`), and active signal codes (e.g. `name-series`, `unknown-account`, `name-pattern`).
- [ ] **19.2 Enforce Mode Captcha Challenge (Task 3.3)**
  - *Setup*: Set `anti-bot.mode: enforce` in `config.yml` and run `/syauth reload`. Connect via LAN address.
  - *Steps*: Connect a client named `Bot_123`.
  - *Expected*: The connection is marked for challenge. Upon join, no login or register prompt appears yet; the player is presented with a captcha title and chat message (`challenge.prompt`) showing the random code and expiration seconds (e.g. 30s). The standard login timeout is paused.
- [ ] **19.3 Command Restriction During Challenge**
  - *Steps*: While the captcha challenge is pending, attempt to execute `/login <password>` or `/register <password> <password>`.
  - *Expected*: The command is rejected with `challenge.required` ("You must complete the verification challenge before logging in."). No database queries, hashing, or throttle tracking occur.
- [ ] **19.4 Incorrect Challenge Submission Kick**
  - *Steps*: While challenge is pending, enter incorrect codes: `/captcha WRONG1`, `/captcha WRONG2`.
  - *Expected*: Player receives `challenge.wrong` with remaining attempts counter. On the 3rd failed attempt (`max-attempts: 3`), the player is disconnected with `challenge.failed`. A failure is recorded in `ChallengeHistory` for the client's IP key.
- [ ] **19.5 Challenge Expiration Kick**
  - *Steps*: Join as a challenged player and remain idle without submitting a code.
  - *Expected*: After `ttl-seconds` (30s) elapse, the periodic challenge sweeper kicks the player with `challenge.failed`.
- [ ] **19.6 Successful Challenge Verification & State Transition**
  - *Steps*: Enter `/captcha [code]` without args to re-display the code. Enter `/captcha <correct_code>` (case-insensitively).
  - *Expected*: Challenge succeeds with `challenge.passed`. The pending challenge is removed (single use). Standard login/register prompt is displayed, and the regular login timeout is resumed.
- [ ] **19.7 Returning Registered Player Skips Challenge**
  - *Steps*: Connect from the same LAN address as an existing registered account whose last IP matches.
  - *Expected*: Due to `trusted-return` (-30 points) or session restoration, the player connects without receiving a captcha challenge.
- [ ] **19.8 Local Blocklist File Immediate Refusal**
  - *Steps*: Add your client's LAN IP address to `plugins/SyAuth/anti-bot/blocklist.txt` and execute `/syauth reload`. Reconnect.
  - *Expected*: Connection is refused at pre-login with `antibot.denied`. Remove the IP from the file and reload to restore access.
- [ ] **19.9 Local Allowlist File Bypass**
  - *Steps*: Add your client's LAN IP address to `plugins/SyAuth/anti-bot/allowlist.txt` and reload. Reconnect even with a suspicious name (e.g. `Bot_999`).
  - *Expected*: IP allowlist match forces decision to `ALLOW`, bypassing all heuristic challenges.

---

### 20. Attack Mode & Operational Controls (Task 3.4)
- [ ] **20.1 Join Flood Attack Mode Activation (Bot Simulator)**
  - *Steps*: Start the test server (`run118`). Run the bot simulator from `tools/botsim/`:
    ```powershell
    node tools/botsim/index.js --host 127.0.0.1 --port 25565 --count 30 --delay 166
    ```
  - *Expected*: 30 connection attempts arrive in ~5 seconds, exceeding the `strict` preset trigger (20 joins in 10s). Attack mode activates: an INFO/WARN line is logged, admins receive `antibot.attack-mode.on` broadcast, and an audit event `ATTACK_MODE_ON` is recorded.
- [ ] **20.2 Anti-Bot Status Inspection**
  - *Steps*: Execute `/syauth antibot status` (or `/slogin antibot status`) as an administrator.
  - *Expected*: Displays mode (`enforce`), preset (`strict`), effective thresholds (challenge: 30, deny: 90), attack mode state (`ACTIVE` with elapsed duration), joins in last 10s and 60s, lifetime statistics (allowed, challenged, denied, passed, failed), and loaded list file sizes with load timestamps.
- [ ] **20.3 Legitimate Player Access During Active Attack Mode**
  - *Steps*: While attack mode is active, have an existing registered player connect from their known LAN IP (`trusted-return`).
  - *Expected*: The legitimate player bypasses challenge and connects normally; `trusted-return` (-30 points) preserves access.
- [ ] **20.4 Unknown Account Hardened to Challenge During Attack Mode**
  - *Steps*: While attack mode is active, connect with an unknown, unregistered account name.
  - *Expected*: Even if the raw score is low, unknown accounts are enforced to at least `CHALLENGE` while attack mode is active.
- [ ] **20.5 Attack Mode Cooldown Recovery**
  - *Steps*: Cease bot connections and wait for `cooldown-seconds` (120 seconds).
  - *Expected*: Once the join rate remains below half of the trigger threshold for the cooldown duration, attack mode deactivates automatically: admins receive `antibot.attack-mode.off` broadcast, an INFO line is logged, and audit event `ATTACK_MODE_OFF` is recorded.
- [ ] **20.6 Manual Administrative Lockdown**
  - *Steps*: Execute `/syauth antibot lockdown on`.
  - *Expected*: Lockdown activates immediately; admins receive `antibot.lockdown.on`; status shows `ACTIVE (lockdown)`. The mode will NOT automatically deactivate regardless of cooldown timer.
  - *Steps*: Execute `/syauth antibot lockdown off`.
  - *Expected*: Lockdown disengages; admins receive `antibot.lockdown.off`; status shows `INACTIVE`.
- [ ] **20.7 Hot List Reloading via /syauth reload**
  - *Steps*: Add an entry or invalid line to `plugins/SyAuth/anti-bot/blocklist.txt` and execute `/syauth reload`.
  - *Expected*: Valid lines are parsed and atomically swapped. Any syntax errors or file I/O warnings are displayed directly to the executing admin, and the previous valid CIDR set remains active if errors prevent loading.



# Stage 4: Bedrock Authentication Verification (SyAuth)

**Environment required for real verification**: a Paper 1.21.4+ server with **Geyser + Floodgate
installed** and an actual **Xbox-authenticated Bedrock client** (Windows 10/11, mobile, or
console). Automated tests cannot prove live Floodgate compatibility; this checklist exists for
that purpose. Report which items were actually executed — never claim a check you did not run.

- [ ] **21.1 Floodgate detection**
  - *Steps*: Start with Floodgate installed, `bedrock.enabled: true`. Then repeat without Floodgate.
  - *Expected*: With Floodgate: `Bedrock authentication enabled (Floodgate API detected).` Without:
    one warning `Floodgate is not installed...`, Java authentication unaffected, no errors.
- [ ] **21.2 Bedrock auto-registration**
  - *Steps*: Join with a Bedrock client under a name that has no account.
  - *Expected*: `Bedrock account created and logged in automatically.` message; player is
    immediately able to move/chat (no password prompt); `/syauth info <player>` shows
    `Platform: Bedrock`; `PlayerAuthenticatedEvent` fires with `BEDROCK_AUTO_REGISTER`; console shows
    `SyAuth` audit entries `BEDROCK_AUTO_REGISTER`.
- [ ] **21.3 Bedrock auto-login**
  - *Steps*: Disconnect and rejoin with the same Bedrock account.
  - *Expected*: `Bedrock account verified...` message; no registration flow; state
    `BEDROCK_AUTO_LOGIN` in the event; `last_login` updated in `/syauth info`.
- [ ] **21.4 Prefix names**
  - *Steps*: Join with the default Floodgate prefix (`.Name`).
  - *Expected*: No `error.invalid-name` kick at pre-login; no captcha challenge; account name keeps
    the prefix exactly as displayed.
- [ ] **21.5 Java/Bedrock collision protection (critical)**
  - *Steps*: Register `Steve` with a Java (cracked) client. Then join with a Bedrock client named
    `Steve` (with or without prefix).
  - *Expected*: Bedrock client is disconnected with `bedrock.name-collision` (or follows the
    password flow when `prevent-name-collision: false`). The Java account's password still works;
    `/syauth info Steve` still shows `Platform: Java`.
- [ ] **21.6 Java cannot claim a Bedrock account (critical)**
  - *Steps*: Note the Bedrock account name (e.g. `.Steve`). Join with a Java client using that name.
  - *Expected*: The Java client is prompted to log in or register; registration reports the name is
    already registered; login fails (generated password is unknown); the Bedrock account is
    unaffected when the real Bedrock player rejoins.
- [ ] **21.7 Anti-bot bypass**
  - *Steps*: With `anti-bot.enabled: true` and `mode: enforce`, join as Bedrock and as an unknown
    Java account.
  - *Expected*: Bedrock join receives no captcha; Java join follows the normal risk flow.
- [ ] **21.8 Configuration invariants**
  - *Steps*: Set `bedrock.require-floodgate: false` (or `never-log-generated-password: false`) and
    run `/syauth reload`.
  - *Expected*: Reload is refused with the validation error; the plugin keeps running with the
    previous configuration (or fails closed at startup on a cold start with the invalid file).
- [ ] **21.9 Floodgate absent / broken**
  - *Steps*: Remove Floodgate with `bedrock.enabled: true` and restart; then restore it.
  - *Expected*: Startup warning only; Java players can register/login normally; after restoring
    Floodgate, Bedrock auto-authentication works again after a full restart.

# Stage 5: Authentication Dialog Verification (SyAuth)

**Environment**: Paper 1.21.9+ (native dialogs) and Paper 1.21.4 (fallback) with a real Minecraft
client (Java for Java flows, Bedrock via Geyser for Bedrock flows).

- [ ] **22.1 Auto-open login dialog**
  - *Steps*: Join a server with `dialog.enabled: true`, `auto-open: true` as an unregistered player.
  - *Expected*: The native dialog appears on 1.21.7+; on 1.21.4 the chat prompt appears instead.
    No fake dialog is ever shown on unsupported versions.
- [ ] **22.2 Registration dialog success**
  - *Steps*: Switch to Register, enter a password twice, submit.
  - *Expected*: `auth.register-success`, dialog closes, no password appears in logs/console.
- [ ] **22.3 Login dialog wrong password**
  - *Steps*: Submit an incorrect password.
  - *Expected*: `auth.wrong-password`, dialog reopens when `reopen-on-failure: true`; after
    `auth.max-failed-attempts` the player is kicked exactly as with `/login`.
- [ ] **22.4 Confirmation mismatch**
  - *Steps*: Register with different password/confirm values.
  - *Expected*: `command.register.passwords-dont-match`, dialog reopens, no account created.
- [ ] **22.5 Cancellation and fallback**
  - *Steps*: Cancel the dialog; then type `/login <password>`.
  - *Expected*: Cancel leaves the player unauthenticated with chat prompts resuming when
    `allow-command-fallback: true`; commands work in every configuration.
- [ ] **22.6 Status dialog and logout**
  - *Steps*: Authenticate, run `/syauth dialog`, press Logout.
  - *Expected*: Status shows authenticated + session expiry; logout ends the session (revokes the
    stored session when `invalidate-on-logout: true`) and returns to the login flow.
- [ ] **22.7 Bedrock player behavior**
  - *Steps*: Join with a Bedrock client on a fresh name (auto-register) and an existing one.
  - *Expected*: No password dialog appears; auto-authentication happens first. Only Bedrock players
    who fall back to the password flow see dialogs.

# Stage 6: Multi-Server Network Verification (SyAuth)

**Environment**: Velocity 4 proxy + MySQL + at least two Paper backends (`auth`, `survival`).
Forwarding configured as documented in `NETWORK_SETUP.md` §6.

- [ ] **23.1 Unauthenticated routing**
  - *Steps*: Join the network with a fresh Java account.
  - *Expected*: The player lands on the `auth` server; attempting `/server survival` is redirected
    back to `auth` while unauthenticated.
- [ ] **23.2 Password login creates a network session**
  - *Steps*: `/register` on the auth server.
  - *Expected*: `PlayerSessionCreatedEvent` fires; `/syauth session <player>` shows `active` with
    an expiry; the proxy log shows a signed `SESSION_CREATED` message when a shared secret is set.
- [ ] **23.3 Server switch without re-authentication**
  - *Steps*: `/server survival`.
  - *Expected*: No login prompt on the second server; `PlayerServerSwitchEvent` shows
    `authenticated=true`; movement is not restricted.
- [ ] **23.4 Session expiry**
  - *Steps*: Set `session.expiration-minutes: 1`, wait, switch servers.
  - *Expected*: Player is returned to the login flow (`PlayerSessionExpiredEvent` on revalidation).
- [ ] **23.5 Logout/password change revocation**
  - *Steps*: `/logout` (or change the password) on one server, then rejoin.
  - *Expected*: Authentication is required again on every backend.
- [ ] **23.6 Admin revocation**
  - *Steps*: `/syauth session revoke <player>` while the player is on another server.
  - *Expected*: The player is returned to the login flow on their current server.
- [ ] **23.7 Bedrock player across servers**
  - *Steps*: Bedrock client auto-registers on `auth`, then switches to `survival`.
  - *Expected*: No password prompt on `survival`; Floodgate identity still verified.
- [ ] **23.8 Database outage**
  - *Steps*: Stop MySQL with `disconnect-on-proxy-auth-failure: true`.
  - *Expected*: Players cannot reach protected servers (deny/redirect); the backend fails closed.
    Restore MySQL and confirm normal operation returns without a restart.
