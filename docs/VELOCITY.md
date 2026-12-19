# Velocity Proxy Support

SyAuth ships a dedicated Velocity plugin (`SyAuth-velocity-<version>.jar`, Java 25) that turns
SyAuth into a centralized, network-wide authentication system.

```
Players → Velocity (SyAuth gate) → shared MySQL → Lobby-1 / Survival-1 / Survival-2 (SyAuth backends)
```

The proxy is the gatekeeper for routing; every backend independently verifies sessions through
the same database. A backend never trusts a proxy message alone.

## Components

| Component | Where | JAR |
|---|---|---|
| SyAuth proxy module | Velocity `plugins/` | `SyAuth-velocity-*.jar` |
| SyAuth backend module | each Paper server `plugins/` | `SyAuth-*.jar` |

Both must point at the **same** MySQL database and use the same `network.shared-secret`.

## Velocity configuration

`plugins/syauth/config.yml`:

```yaml
enabled: true

authentication-server: auth            # players land here before authentication

allowed-servers-before-authentication:
  - auth

authenticated-server-access: []         # empty = authenticated players may join any server

block-unauthenticated-server-switch: true
disconnect-on-proxy-auth-failure: true  # kick when the session database itself fails

revalidation-seconds: 5

network:
  shared-secret: ""                    # ≥ 16 chars; identical on all backends

storage:                               # must match the backends
  type: mysql
  mysql:
    host: db.internal
    port: 3306
    database: syauth
    username: syauth
    password: ""
    parameters: "useSSL=false&serverTimezone=UTC"
    pool:
      maximum-pool-size: 10
      minimum-idle: 2
```

## Gate behavior

- `PostLoginEvent`: sessions are validated against the shared database (cached per connection).
- `PlayerChooseInitialServerEvent`: unauthenticated players are sent to `authentication-server`.
- `ServerPreConnectEvent`: every connect and server switch is evaluated by `ServerGate`:

  | Cached state | Target | Result |
  |---|---|---|
  | authenticated | any | allow |
  | unauthenticated | auth server / allowed-before list | allow |
  | unauthenticated | protected server (gate enabled) | redirect to auth server |
  | unauthenticated | protected server, no auth server configured | deny (kick) |
  | validation failed (DB down) | any non-auth target | deny when `disconnect-on-proxy-auth-failure: true`, else redirect |

- Allowed connections also trigger an asynchronous refresh, so revocations propagate quickly.
- `DisconnectEvent` clears the cached connection.

## Proxy ↔ backend communication

Correctness never depends on messages: the shared database is authoritative and is polled
(`revalidation-seconds`, backend revalidation every 60 s). Messages are an optional low-latency
layer on channel `syauth:v1`:

- Payload: `version | type | timestamp | nonce | playerUuid | accountId | expiry | reason | HMAC-SHA256`
- HMAC-SHA256 over the payload with the shared secret, compared in constant time.
- Timestamp window ±60 s, single-use nonce cache (replay protection), format version check.
- The proxy accepts messages only from backend `ServerConnection` sources and rejects anything
  unsigned, malformed, stale, or replayed. Client-originated messages on this channel are dropped
  unconditionally — a player can never forge a session notification.

## What is authenticated at the proxy vs. the backend

| Layer | What it proves |
|---|---|
| Velocity online-mode + modern forwarding | The player owns the Mojang account (server UUIDs) |
| Floodgate | The player is Xbox-verified Bedrock (XUID-derived UUID) — identity authority |
| Backend SyAuth | The SyAuth password / Bedrock auto-auth completed (sessions in the shared DB) |
| Velocity SyAuth gate | The network session is valid right now (routing) |

Offline-mode backends behind a correctly configured online-mode proxy are safe: player UUIDs come
from the proxy's verified profiles.

## Floodgate in networks

Install Floodgate at the proxy level (Velocity) and the backends continue to use SyAuth's
built-in Bedrock verification. Bedrock players authenticate on any server through the shared
session; nothing about the Floodgate identity model changes behind a proxy. See
[BEDROCK-AUTHENTICATION.md](BEDROCK-AUTHENTICATION.md).

## Diagnostics

- Proxy startup log: `SyAuth Velocity gate enabled: auth server=…, shared database=mysql, messaging=enabled`.
- Without a shared secret: `messaging disabled (database polling)` — fully functional, higher
  revocation latency.
- `authentication-server` not configured: the gate cannot enforce routing; SyAuth logs an error and
  never silently allows protected traffic (players stay on the default server).

## Compatibility

- Velocity 4.x API (Java 25). Velocity 3.x is not targeted by this artifact.
- Backends: Paper 1.21.4–26.4 with the SyAuth backend module.
- Redis and other message buses are intentionally out of scope for this version.