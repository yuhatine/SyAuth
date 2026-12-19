# Persistent Cross-Server Sessions

SyAuth can store authentication sessions in the shared database so a player who authenticated
once can move between servers (and reconnect) without retyping a password.

## Behavior

1. Player joins a server (or the network through Velocity).
2. SyAuth checks for a valid session bound to the player UUID at pre-login (async).
3. Valid session → authenticated with `AuthMethod.SESSION`; no prompt, no captcha.
4. No session → normal login/registration interface (dialog or chat).
5. Successful authentication (password, Bedrock auto-auth, forced login) creates a session row.
6. Server switches do not invalidate the session; it remains valid until it expires or is revoked.
7. When the session expires, the player is returned to the unauthenticated state and prompted again
   (unless a valid Floodgate Bedrock identity re-authenticates them).

Sessions are authoritative in the database. The local in-memory cache is only an optimization:
online players are revalidated every 60 seconds, and a revoked/expired session drops them even if
their local server never saw a message.

## Configuration

```yaml
session:
  enabled: true                 # required for any session behavior
  timeout-minutes: 10           # legacy IP session (standalone, in-memory)
  share-across-servers: true    # persistent database sessions
  expiration-minutes: 30        # session lifetime from creation
  refresh-on-activity: false    # slide expiration while the player is active
  invalidate-on-logout: true
  invalidate-on-password-change: true
  invalidate-on-ip-change: false  # requires privacy.store-ip: true
  security:
    bind-to-uuid: true
    use-secure-session-tokens: true
    never-store-plaintext-tokens: true
    prevent-session-replay: true
```

Validation rules:

- `share-across-servers: true` requires `session.enabled: true`.
- For cross-server sessions the four `security` flags must remain `true`; setting any to `false`
  is a configuration error (fail closed).
- `invalidate-on-ip-change: true` requires `privacy.store-ip: true`.
- Using cross-server sessions on SQLite logs a warning: multiple servers need a shared MySQL.

## Storage schema

```
syauth_sessions(
  id, account_id, player_uuid UNIQUE, session_token_hash,
  created_at, expires_at, last_activity, revoked, bound_ip
)
```

- One row per player identity; a new login replaces the row and invalidates the previous token hash.
- Tokens are 32 random bytes (base64url); only the SHA-256 hash is stored. Plaintext tokens never
  touch the database, logs, or chat.
- Expiration is enforced server-side against the stored `expires_at`; an expired session is never
  silently extended. `refresh-on-activity` only slides the expiry while the session is still valid.
- Expired rows are purged after a 24-hour retention window by the periodic maintenance task.

## Revocation

| Trigger | Effect |
|---|---|
| `/logout` | Revokes the player's session (`invalidate-on-logout`) |
| Password change (self or admin) | Revokes every session of the account (`invalidate-on-password-change`) |
| `/syauth session revoke <player>` | Revokes the account's sessions and drops the online player |
| `/syauth session revokeall <player>` | Same account-wide revocation (kept for explicit administration) |
| Session expiry | Dropped during revalidation; `PlayerSessionExpiredEvent` |
| Session rejected on another server | Signed proxy message + revalidation drop the player |

## Administrator commands

```
/syauth session <player>          # show state, creation, expiry, last activity
/syauth session revoke <player>   # revoke and unauthenticate the online player
/syauth session revokeall <player># revoke all sessions of the account
```

All require `syauth.admin`.

## Public events

- `PlayerSessionCreatedEvent` — session stored after authentication (player, account id, expiry, method)
- `PlayerSessionExpiredEvent` — session expired and the player was returned to unauthenticated
- `PlayerSessionRevokedEvent` — logout, password change, or administrator revocation
- `PlayerUnauthenticatedEvent` — player left the authenticated state (reason code)
- `PlayerServerSwitchEvent` — player arrived on this server with the resolved authentication state

## Limits

- Offline-mode UUIDs are derived from usernames; on an offline-mode **proxy** a name-squatter can
  inherit the UUID and therefore a session. Run the proxy in online mode (modern forwarding) or
  accept this inherent offline-mode limitation.
- `refresh-on-activity` never revives an already expired session.
- Sessions are not shared with plugins that keep their own authentication state; they integrate via
  the public API/events.