# Database Migration (SQLite → MySQL)

SyAuth ships an additive migration command for moving an existing SQLite installation to
MySQL/MariaDB.

## Before you migrate

1. **Back up `plugins/SyAuth/accounts.db`** (and its `-wal`/`-shm` files if present) while the
   server is stopped. The migration refuses to run without an explicit confirmation flag.
2. Configure the MySQL target in `plugins/SyAuth/config.yml`:

   ```yaml
   storage:
     type: sqlite            # keep running on SQLite for now
     sqlite-file: accounts.db
     mysql:
       host: db.internal
       port: 3306
       database: syauth
       username: syauth
       password: "…"
       parameters: "useSSL=false&serverTimezone=UTC"
       pool:
         maximum-pool-size: 10
         minimum-idle: 2
   ```

3. Start the server and verify the MySQL block validates (invalid settings abort startup).

## Running the migration

```
/syauth migrate mysql backup-confirmed
```

- Requires `syauth.admin`.
- The SQLite file is opened **read-only** (`mode=ro`) and is never modified, deleted, or truncated.
- Accounts are copied with: normalized name, display name, Argon2id password hash, registration
  timestamp, registration IP, last login timestamp/IP, identity UUID, and platform.
  **Internal auto-increment ids are not preserved** (MySQL assigns new ids); identity UUIDs are.
- Rows whose `name_lower` or `uuid` already exists in MySQL are **skipped**, never overwritten.
  Conflicting rows are reported as a count.
- Audit history is copied only when the target `audit_log` is empty; otherwise it is skipped with
  a notice so re-running the command can never duplicate forensic records.
- No credentials appear in the output or logs; only row counts and failures are reported.

## After the migration

1. Verify with `/syauth info <player>` for a few accounts (platform, timestamps).
2. Stop the server.
3. Change `storage.type` to `mysql`.
4. Start the server. The log must show `Storage backend: MYSQL (schema initialized, pool of N)`.
5. Keep the original `accounts.db` archived until you are satisfied; it is never touched by
   SyAuth after the switch.

## Rollback

Set `storage.type` back to `sqlite` and restart. The archive of `accounts.db` is unchanged, so
accounts created **after** the switch (in MySQL) do not exist in SQLite — plan the cutover for a
quiet period or re-run the migration in the other direction manually.

## Multi-server note

For a network, every Paper backend and the Velocity proxy must point at the **same** MySQL
database with the same session settings. See [NETWORK_SETUP.md](NETWORK_SETUP.md).