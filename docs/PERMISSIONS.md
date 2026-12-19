# Permissions

| Permission | Default | Description |
|---|---|---|
| `syauth.admin` | `op` | Grants access to all `/syauth` (aliases `/sya`, `/slogin`) administrative subcommands. |
| `syauth.bypass.ip-limit` | `false` | Exempts the player from `registration.max-accounts-per-ip`. Applies to both `/register` and automatic Bedrock registration. |
| `syauth.dialog` | `true` | Allows any player to open the personal authentication status dialog with `/syauth dialog`. |

Player authentication commands (`/register`, `/login`, `/logout`, `/changepassword`,
`/unregister`, `/captcha`) require no permission.

## Migration from SwiftLogin

| SwiftLogin node | SyAuth node |
|---|---|
| `swiftlogin.admin` | `syauth.admin` |
| `swiftlogin.bypass.ip-limit` | `syauth.bypass.ip-limit` |

Update permission plugin groups accordingly. Bukkit does not support permission-node aliases in
`plugin.yml`, so the old nodes have no effect in SyAuth.

## Internal permission checks

- `syauth.admin` is also used when the anti-bot subsystem notifies online administrators about
  lockdown/attack-mode transitions.
