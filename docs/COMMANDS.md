# Commands

## Player commands

| Command | Aliases | Permission | Usage |
|---|---|---|---|
| `/register <password> [confirm]` | `/reg` | — | Create an account. A confirmation argument is required when `auth.require-password-confirmation` is true. |
| `/login <password>` | `/l` | — | Authenticate an existing account. |
| `/logout` | — | — | End the current authenticated session. |
| `/changepassword <old> <new>` | `/changepass` | — | Change the password of the authenticated account. |
| `/unregister <password>` | — | — | Delete the account after verifying the password. |
| `/captcha [code]` | `/verify` | — | Complete an anti-bot verification challenge. |

These commands are available to unauthenticated players (whitelisted by `CommandGate`) and are
unchanged from the original SwiftLogin player contract.

## Administrator commands

Main command: `/syauth`
Aliases: `/sya` (primary alias), `/slogin` (legacy compatibility alias)
Permission: `syauth.admin` (default: op)

| Subcommand | Description |
|---|---|
| `/syauth reload` | Reload `config.yml` and language catalogs. Sessions are kept. Changes to hashing, storage, privacy, or audit settings report that a restart is required. |
| `/syauth info <player>` | Show account details: real name, registration time, last login, platform (Java/Bedrock), last IP. Works for online and offline players with stored accounts. |
| `/syauth unregister <player>` | Delete a player's account. |
| `/syauth changepassword <player> <new>` | Force-set a player's password (validated against password policy). |
| `/syauth forcelogin <player>` | Force-authenticate an online player (`AuthMethod.FORCED`). |
| `/syauth unlock <player>` | Clear brute-force throttle locks for a player. |
| `/syauth unlock-ip <ip>` | Clear brute-force throttle locks for an IP address. |
| `/syauth audit <player> [count]` | Show recent audit log entries for an account. |
| `/syauth session <player>` | Show session state, creation, expiry and last activity. |
| `/syauth session revoke <player>` | Revoke the account's sessions and unauthenticate the online player. |
| `/syauth session revokeall <player>` | Revoke all sessions of the account (explicit administration). |
| `/syauth migrate mysql backup-confirmed` | Copy SQLite accounts/audit into the configured MySQL target (read-only source). |
| `/syauth antibot status` | Show anti-bot status. |
| `/syauth antibot lockdown <on\|off>` | Toggle lockdown mode. |
| `/syauth antibot score <player>` | Show the risk assessment for a player. |

| `/syauth dialog` | Open the personal authentication status dialog (permission `syauth.dialog`, default true). |

Tab completion is available for subcommands, session actions, online players, and audit counts.

## Command logging protection

`SensitiveCommandMatcher` + `CommandLogFilter` filter Log4j2 log events so passwords typed into
`/login`, `/register`, `/changepassword`, `/unregister`, and `/syauth changepassword` (including
`/syauth:`-prefixed and `/sya`-aliased forms) never reach the server log.
