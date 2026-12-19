# Authentication Dialogs

SyAuth replaces password typing with native Minecraft dialogs where the server supports them, and
falls back to the original chat prompts and commands everywhere else.

## Availability (verified)

| Paper version | Native dialogs | Fallback |
|---|---|---|
| 1.21.4, 1.21.5, 1.21.6 | ✗ (Dialog API not present) | chat prompts + `/login` `/register` |
| 1.21.7 – 1.21.11 | ✓ (verified on 1.21.9/1.21.11 boot tests) | — |
| 26.1 – 26.4 | ✓ (verified on 26.4 boot test) | — |

Detection is a runtime check (`io.papermc.paper.dialog.Dialog` + `Audience.showDialog`). SyAuth's
bytecode target stays Java 17; the dialog API is accessed exclusively through isolated
reflection (`DialogSupport`), so nothing is loaded on servers without the API and no unsupported
API is ever called.

On fallback servers the startup log states it explicitly:

```
Native Dialog API unavailable on this Paper version; authentication uses chat prompts and commands.
```

Dialogs are never faked: the fallback is the real chat/command flow.

## Features

| Dialog | Contents |
|---|---|
| Login | username implied by context, password input, **Login** button, **Register** switch, **Cancel** |
| Registration | password + confirmation inputs, **Register** button, **Back to login**, **Cancel** |
| Status (`/syauth dialog`) | authentication state, session expiry (when sessions are on), **Logout** button for authenticated players |

## Configuration

```yaml
dialog:
  enabled: true
  auto-open: true              # open automatically for unauthenticated players on join
  reopen-on-failure: true      # reopen after a failed login/registration
  show-session-information: true
  login:
    enabled: true
    title: "SyAuth Login"
    description: "Enter your password to access the server."
  register:
    enabled: true
    title: "SyAuth Registration"
    description: "Create your account to continue."
  behavior:
    allow-command-fallback: true   # keep chat prompts and /login /register available
    close-after-success: true      # close the dialog after successful authentication
    prevent-unauthenticated-interaction: true
```

Notes:

- `enabled: false` → chat prompts and commands, exactly like before this feature existed.
- `allow-command-fallback: false` → while a dialog is on screen, chat reminder prompts are
  suppressed (commands still work if the player types them; there is no other input path).
- `prevent-unauthenticated-interaction: true` (default) keeps the full interaction restriction for
  unauthenticated players while the dialog layer is active. `false` lets the periodic chat
  reminders continue alongside dialogs. Movement/block/chat restrictions are never lifted by this
  setting — it is a core security invariant of SyAuth.
- Changing these values requires `/syauth reload`; no restart.

## Security properties

- Dialog submissions go through the **same** `AccountService` pipeline as the commands: password
  policy, blacklist, Argon2id hashing, IP throttle, failed-attempt limits, audit events, and a
  single `PlayerAuthenticatedEvent`.
- Passwords are read into `char[]`, handed to the account service (which zeroes them), and never
  logged, stored, or broadcast. Failed dialogs show the standard message keys.
- One submission per dialog action (`ClickCallback.Options` uses = 1, lifetime 5 min) plus a
  server-side in-flight guard blocks duplicate login/register submissions.
- Closing/cancelling a dialog leaves the player unauthenticated; the periodic reminder resumes.
- Disconnects during authentication cancel naturally (the account service completes offline and the
  join state is discarded).
- Bedrock players are unaffected: verified auto-authentication happens before any dialog would
  open, so Bedrock players never see a password dialog for auto-login flows.

## Testing

Unit tests cover the dialog orchestration with a fake opener (open/close, fallbacks, disabled
configuration, login/register success and failure, confirmation mismatch, duplicate submission,
reminder suppression). The reflection bridge itself is exercised on real Paper servers through the
boot matrix (`Native authentication dialogs enabled` on 1.21.9+, `chat-fallback` on 1.21.4), and
`docs/MANUAL_TESTS.md` §22 lists the client-driven checks that require an actual Minecraft client.