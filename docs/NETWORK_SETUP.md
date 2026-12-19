# Network Setup

Complete recipes for common deployments. **No real credentials appear in this document** —
replace `DB_HOST`, `DB_PASSWORD`, and `SHARED_SECRET_PLACEHOLDER` with your own values.

## 1. Standalone Paper server with SQLite (simplest)

1. Put `SyAuth-*.jar` in `plugins/`.
2. Leave `storage.type: sqlite` (default) and `session.share-across-servers: false`.
3. Players use `/register` and `/login`.

## 2. Standalone Paper server with MySQL

1. Create a database and a dedicated user:

   ```sql
   CREATE DATABASE syauth CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'syauth'@'%' IDENTIFIED BY 'DB_PASSWORD';
   GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX ON syauth.* TO 'syauth'@'%';
   FLUSH PRIVILEGES;
   ```

2. Set `storage.type: mysql` and fill the `storage.mysql.*` block in `plugins/SyAuth/config.yml`.
3. Restart and confirm: `Storage backend: MYSQL (schema initialized, pool of N)`.
4. If you had a SQLite database, migrate it: see [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md).

## 3. Velocity network with MySQL

Servers:

```
players ──► Velocity (SyAuth-velocity jar)
               │  gate + sessions (shared MySQL)
               ├──► auth    (Paper + SyAuth, bedrock.enabled optional)
               ├──► lobby   (Paper + SyAuth)
               └──► survival(Paper + SyAuth)
```

1. **MySQL**: create the database and user (see §2). Use one database for all servers.
2. **Velocity**:
   - Install `SyAuth-velocity-*.jar` in Velocity's `plugins/`.
   - Configure `plugins/syauth/config.yml`: `storage.type: mysql`, credentials, and
     `network.shared-secret` (≥16 characters, same value everywhere).
   - Configure `authentication-server: auth` and list the auth/lobby servers as needed.
3. **Every Paper backend**:
   - Install `SyAuth-*.jar`, set the same `storage.mysql.*` and `network.shared-secret`.
   - Set `session.enabled: true` and `session.share-across-servers: true`.
4. **Forwarding** (see §6): Velocity must use modern forwarding with a private secret, and backends
   must use the matching Velocity forwarding plugin/setting.
5. Start order: MySQL → Velocity → backends. Confirm logs:
   - Proxy: `SyAuth Velocity gate enabled: auth server=auth, shared database=mysql, messaging=enabled`.
   - Each backend: `Storage backend: MYSQL ...` and `Native authentication dialogs enabled ...`
     (or the chat-fallback line on Paper 1.21.4–1.21.6).

## 4. Velocity network with Floodgate (Bedrock players)

1. Install Geyser + Floodgate at the **proxy** (recommended) so the proxy holds the Xbox identity.
2. Keep the backends unchanged; SyAuth's Bedrock detection runs on the backends as usual.
3. Bedrock players auto-register/auto-login on their first server and keep that session across
   switches. See [BEDROCK-AUTHENTICATION.md](BEDROCK-AUTHENTICATION.md).

## 5. Multiple backend servers

- All servers must use the **same database**; never give each backend its own database.
- Session settings (`session.*`) and the shared secret must match on every backend, otherwise one
  server may keep a player authenticated after another revoked their session.
- Anti-bot settings may differ per server (they are local heuristics).

## 6. Velocity forwarding (trusted identity)

Required for correct UUIDs on backends:

1. In `velocity.toml`:

   ```toml
   player-info-forwarding-mode = "modern"
   forwarding-secret-file = "forwarding.secret"   # contains a long random secret
   ```

   Generate the secret with `/dev/urandom | base64 | head -c 32 > forwarding.secret` (Linux) or
   `openssl rand -base64 32`. **Never commit it.**

2. On every backend, install the Velocity proxy plugin (e.g. `velocity-forwarding`) or set the
   matching backend setting so the forwarding secret is trusted.

Rules:

- Do **not** use `legacy` forwarding in production; `modern` (or `none` with TLS at the edge) is
  required for verifiable player identities.
- Never expose the forwarding secret; treat it like a database password.
- Never trust unverified forwarding data: SyAuth verifies sessions through the database, not via
  forwarded fields.

## 7. Security checklist

- [ ] Database reachable only from the internal network, dedicated least-privilege user.
- [ ] `network.shared-secret` ≥ 16 chars, identical on proxy + backends, never committed.
- [ ] Velocity forwarding secret private and uncommitted.
- [ ] Proxy in online mode with modern forwarding.
- [ ] SyAuth password flow still required for Java players; Bedrock identity verified by Floodgate.
- [ ] `syauth.admin` reserved for real administrators (console included).
- [ ] Backups of `accounts.db`/MySQL taken before upgrades.