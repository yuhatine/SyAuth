# Anti-Bot Protection Subsystem

This document describes the design, list formats, risk engine, tuning, and operational limits of the SyAuth anti-bot subsystem.

---

## What this does and does not do

### What it does
- Evaluates incoming player connections at pre-login and post-join against configurable heuristics and reputation lists.
- Tracks connection attempt frequencies per IP key and globally using sliding windows with 1-second buckets.
- Detects automated bot username series patterns (e.g. `Bot_1`, `Bot_2`) and digit-heavy generated names.
- Compares connection attributes against local CIDR IP allowlists, greylists, and blocklists.
- Calculates an aggregate risk score to decide whether to allow the connection, issue an in-game captcha code challenge, or refuse the connection immediately.
- Dynamically activates an automated attack mode during connection floods to tighten verification thresholds while permitting verified returning players to connect normally.

### What it does not do
- **It does not stop network-level floods (handshake, ping, bandwidth):** SyAuth operates inside the Minecraft Paper server application layer. It cannot prevent exhaustion of server network bandwidth, TCP SYN floods, raw TCP connection floods, or Minecraft handshake packet floods that saturate the server networking threads before reaching Bukkit pre-login events. To defend against network-level and bandwidth floods, use an external firewall (e.g., Linux iptables/nftables), TCPShield, Cosmic Guard, Cloudflare Spectrum, or a dedicated proxy layer.
- **It does not authenticate players:** Anti-bot decisions only dictate whether an extra obstacle (such as a captcha challenge) is presented or if the connection is refused. Passing a challenge or matching an allowlist only produces an `ALLOW` decision; authentication requires valid credentials or an active session.

---

## Lists

SyAuth uses three local CIDR IP list files stored in the plugin's data folder under `anti-bot/`:
- `anti-bot/allowlist.txt`: IPs matching this list always evaluate to `ALLOW` (bypassing risk scoring and challenges) and take precedence over the blocklist.
- `anti-bot/greylist.txt`: IPs matching this list receive additional risk points (+25 default).
- `anti-bot/blocklist.txt`: IPs matching this list are immediately refused at pre-login (`DENY`).

### File Format Rules
1. **Entries:** Each line specifies an IPv4 or IPv6 CIDR range (e.g., `192.168.1.0/24`, `2001:db8::/32`) or a bare IP address (e.g., `1.2.3.4` equivalent to `/32`, `::1` equivalent to `/128`).
2. **Prefix Limits:** To prevent accidental total lockouts or disabling protection (such as an accidental `0.0.0.0/0`), prefixes shorter than `/8` for IPv4 or `/16` for IPv6 are rejected as errors.
3. **Comments:** The `#` character begins a comment, whether on a line by itself or following an entry.
4. **Blank Lines:** Blank and whitespace-only lines are ignored.
5. **Capacity Cap:** At most 500,000 entries are allowed per file; subsequent entries are rejected with errors.
6. **Error Handling:** Lines with syntax errors log a warning with the line number; valid lines in the file are still loaded. If a file cannot be read during reload, the previous list remains in memory.

---

---

## Presets and signals

### Signals and Default Points

All signal point weights can be customized or overridden via `anti-bot.weights` in `config.yml`:

| Signal Code | Evaluation Rule | Default Points |
|---|---|---|
| `ip-rate-1` | 4 to 7 connection attempts from the IP in the join window | +20 |
| `ip-rate-2` | 8 to 14 connection attempts in window | +40 (replaces `ip-rate-1`) |
| `ip-rate-3` | 15 or more connection attempts in window | +70 (replaces lower tiers) |
| `greylist` | IP matches a range in `anti-bot/greylist.txt` | +25 |
| `name-pattern` | Username matches one of `names.suspicious-patterns` regexes | +30 |
| `name-series` | 3+ distinct names of the same series seen from the IP in series window | +35 |
| `name-digit-heavy` | Username has length >= 8 and >= 60% numeric digits | +10 |
| `unknown-account` | No registered account exists for the username | +10 |
| `trusted-return` | Account exists and last login IP key matches connecting IP key | -30 |
| `challenge-failures` | Recent failed challenges from the IP key (per failure, max 2 counted) | +40 each |
| `attack-mode` | Attack mode is active and connection is not `trusted-return` | +30 |
| `brand-missing` | No client brand received after the check delay | +25 |
| `brand-blocked` | Client brand matches an entry in `client.blocked-brands` | +40 |
| `locale-missing` | No client locale received after the check delay | +10 |

### Presets and Thresholds

Presets define default threshold values when `challenge-threshold`, `deny-threshold`, or `trigger-joins-per-10s` are set to `0`:

| Preset | Challenge At | Deny At | Attack Mode Trigger |
|---|---|---|---|
| `light` | 50 | 120 | 40 connections per 10 s |
| `strict` | 30 | 90 | 20 connections per 10 s |
| `paranoid` | 15 | 70 | 10 connections per 10 s |

Any non-zero value specified in `config.yml` overrides the corresponding preset default. These threshold values are starting baselines intended to be tuned on real traffic.

### List Precedence and Rules
1. **Blocklist (`anti-bot/blocklist.txt`):** An IP matching the blocklist results in an immediate `DENY` decision regardless of the computed score.
2. **IP Allowlist (`anti-bot/allowlist.txt`):** An IP matching the allowlist always evaluates to `ALLOW` regardless of score, and takes precedence over the blocklist (curated by administrator).
3. **Name Allowlist (`allowlist-names`):** A username on the name allowlist evaluates to `ALLOW` **only if** a registered account already exists for that name. If no account exists, the name allowlist rule does nothing. The name allowlist never overrides an IP blocklist.
4. **Empty IP Keys:** When the IP key is empty (e.g. loopback unusable, exempt IP, or behind a tunnel that does not forward client IPs), IP-based signals (`ip-rate-*`, `greylist`, `name-series`, `challenge-failures`, `trusted-return`) are skipped.
5. **Observe Mode:** When `anti-bot.mode` is set to `observe` (or during Task 3.2), the risk engine evaluates all connections, updates counters, logs audit entries, and records scores, but connection outcomes are not modified.

---

## Tuning

### Inspecting Live Scores
Administrators can inspect the latest anti-bot assessment for any player who recently attempted to connect:
```
/syauth antibot score <player>
```
This displays:
- The total computed risk score.
- The resulting decision (`ALLOW`, `CHALLENGE`, `DENY`).
- All triggered signal codes and their point contributions.

### Reviewing Audit Records
Whenever an evaluation results in a decision other than `ALLOW`, an audit event of type `ANTIBOT_ASSESSED` is recorded:
```
/syauth audit <player> [count]
```
The audit record detail contains:
`decision=<decision>;score=<score>;signals=<signal-codes>`
Only fixed signal codes appear in the audit trail.

### Recommended Tuning Workflow
1. Start in `observe` mode on your live or staging server.
2. Review scores of legitimate players connecting and joining via `/syauth antibot score <name>` and `/syauth audit <name>`.
3. Check for false positives: if legitimate players from certain networks or names score above the challenge threshold, adjust `weights` or whitelist specific ranges in `anti-bot/allowlist.txt`.
4. Once comfortable with the baseline scores, switch to `enforce` mode.

---

## Limits

The anti-bot subsystem provides application-layer defense against automated connection floods and credential stuffing, but operators must understand its concrete operational limits:

1. **No Protection Against Handshake, Ping, or Bandwidth Floods:**
   SyAuth runs inside the Minecraft Paper server. Floods targeting the TCP layer, raw connection limits, Minecraft handshake packets, server list pings, or saturating network bandwidth must be mitigated by an upstream firewall (iptables/nftables), anti-DDoS proxy (TCPShield, Cosmic Guard, Cloudflare Spectrum), or reverse proxy.

2. **Captcha Code Scope:**
   The in-game captcha code challenge (`/captcha <code>`) stops generic join-and-spam bots that flood chat or try to crash the server without reading in-game messages. However, it does not stop sophisticated, targeted bots designed specifically to parse chat messages and auto-submit the code.

3. **Client Brand and Locale Falsification:**
   The client brand (`minecraft:brand` channel) and client locale are supplied by the Minecraft client. Modified clients and bots can easily spoof their brand string to `vanilla` or forge a valid locale string. For this reason, brand and locale signals carry low weights in the risk engine and serve only as supplementary indicators.

4. **Weakness Behind Reverse Proxies, Tunnels, and IPv6 Rotation:**
   - When the Minecraft server operates behind a reverse proxy, SSH tunnel, or TCP port forwarder that does not forward real client IP addresses (or without BungeeCord/Velocity proxy IP forwarding configured), all incoming connections appear to originate from loopback (`127.0.0.1`) or the tunnel host IP.
   - Loopback is treated as unusable by default to prevent cross-account lockouts.
   - If trusted proxy/tunnel IP addresses must be exempt from IP throttling, add them to `ip.exempt-addresses` in `config.yml`.
   - On IPv6, clients or bots rotating addresses within a `/64` allocation will appear under different IP keys. Rate tracking and challenge history will not aggregate across rotating `/64` addresses unless CIDR-level aggregation is applied upstream.

5. **Bedrock / Geyser Interoperability:**
   Bedrock players connecting via Geyser (or Floodgate) often share the Geyser server's IP address and frequently share common name prefixes (e.g. `.` or `_`). To prevent legitimate Bedrock players from tripping rate thresholds or series detection:
   - Add the Geyser host address to `ip.exempt-addresses`.
   - Ensure `names.suspicious-patterns` and `auth.name-pattern` allow your configured Geyser prefix.

6. **Presets Are Starting Baselines:**
   The thresholds defined in `light`, `strict`, and `paranoid` presets are sensible starting defaults. Optimal settings depend on your server's player community size, join rates, and proxy architecture. Always monitor live traffic in `observe` mode before locking down production servers with `enforce`.

