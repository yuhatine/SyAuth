# MySQL and MariaDB Storage

SyAuth supports two database backends:

| Backend | Use case | Driver |
|---|---|---|
| SQLite (default) | Single standalone server | Provided by Paper (`org.sqlite.JDBC`) |
| MySQL / MariaDB | Production networks, multiple backend servers, Velocity | `mysql-connector-j` 9.7.0, shaded and relocated into the SyAuth jar |

Both backends implement the same repository contracts; every authentication operation (accounts,
audit log, sessions) uses the selected backend. There is no "MySQL for some tables, SQLite for
others" mode.

## Configuration

```yaml
storage:
  type: mysql            # sqlite | mysql
  sqlite-file: accounts.db   # used when type: sqlite

  mysql:
    host: localhost
    port: 3306
    database: syauth
    username: syauth
    password: ""          # never commit a real password
    parameters: "useSSL=false&serverTimezone=UTC"
    pool:
      maximum-pool-size: 10    # 1..64
      minimum-idle: 2          # 0..maximum-pool-size
      connection-timeout: 5000 # ms, 250..120000
      idle-timeout: 600000     # ms, 10000..3600000
      max-lifetime: 1800000    # ms, 30000..7200000
```

- UTF-8 is always enforced: `characterEncoding=UTF-8` and `useUnicode=true` are appended when the
  parameters string does not already contain them. Tables use `utf8mb4_unicode_ci`.
- The password is only passed to HikariCP. It never appears in logs, error messages, or
  `/syauth` output; `MysqlSettings#toString()` redacts it.
- `storage` changes require a server restart (reported by `/syauth reload`).

## Schema

SyAuth creates the schema automatically on first start:

- `accounts` — `id BIGINT AUTO_INCREMENT`, `name_lower` (unique), `real_name`, `password_hash`,
  `registered_at`, `registered_ip`, `last_login_at`, `last_ip`, `uuid` (unique when not null),
  `platform` (`JAVA`/`BEDROCK`).
- `audit_log` — indexed forensic event log.
- `syauth_sessions` — one row per player identity (`player_uuid` unique), token hash, timestamps,
  revoked flag, bound IP.
- `syauth_meta` — schema version (`schema_version`), used instead of SQLite's `PRAGMA user_version`.

Identifiers never come from user input; all statements use `PreparedStatement`. Account inserts use
`INSERT IGNORE` so concurrent registrations and UUID conflicts are rejected without exceptions
(the per-IP limit check remains a single atomic `INSERT ... SELECT ... WHERE NOT EXISTS`).

## Pooling and failure behavior

- HikariCP (`6.3.0`) pools connections; `connection-timeout` bounds pool waits.
- Startup verifies connectivity (`SELECT 1`); failure aborts startup and SyAuth enters its
  fail-closed guard — logins are refused rather than allowed.
- Lost connections are replaced by the pool; a database outage makes login attempts fail closed
  (the player sees `error.unavailable`, never an unauthenticated grant).
- All database access runs on SyAuth's single storage executor thread, never on the server main
  thread. Session validation at pre-login waits at most 3 seconds per connection.

## Security notes

- Use a dedicated MySQL user restricted to the SyAuth database (SELECT/INSERT/UPDATE/DELETE +
  CREATE/ALTER/INDEX for schema creation). Do not use `root` in production.
- Prefer `useSSL=true` and a trusted CA when the database is not on the same host.
- Never expose the database port publicly; bind it to the internal network or localhost.
- Back up the database before upgrading SyAuth.

## Tested versions

- MariaDB 10.11 (integration tests run against a real server; see `docs/MANUAL_TESTS.md`).
- MySQL 8.0 compatibility is covered by the CI database matrix (`mysql:8.0` service); the code uses
  the same MySQL Connector/J path and no MariaDB-specific SQL.

## Related

- [Database migration](DATABASE_MIGRATION.md)
- [Network setup](NETWORK_SETUP.md)
- [Session system](SESSION_SYSTEM.md)