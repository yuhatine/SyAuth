# SyAuth

SyAuth is a high-performance, subscription-grade authentication and anti-bot plugin for Paper servers (supporting offline-mode and online-mode networks).

## Supported Versions

- Paper and Paper forks (Purpur) from 1.18.2 to 26.x
- Java 17, 21, and 25 runtimes
- Single unified jar targeting bytecode release 17

## Commands

### Player Commands
- `/register <password> [confirm]` (alias: `/reg`) - Register a new account credentials.
- `/login <password>` (alias: `/l`) - Authenticate an existing account.
- `/logout` - Log out of current session.
- `/changepassword <old> <new>` (alias: `/changepass`) - Change current account password.
- `/unregister <password>` - Delete current account and return to unregistered state.

### Administrator Commands (alias: `/slogin`)
- `/syauth reload` - Reload configuration and language catalogs without dropping player sessions.
- `/syauth info <player>` - Inspect account registration timestamp, last login, and IP.
- `/syauth unregister <player>` - Delete an account for an online or offline player.
- `/syauth changepassword <player> <new>` - Forcefully reset a player's password.
- `/syauth forcelogin <player>` - Forcefully authenticate an online player.

## Public Developer API

SyAuth provides a public Java API for third-party plugins in the `api` module:

```java
// Access via provider
SyAuthApi api = SyAuthProvider.get();

// Or access via Bukkit ServicesManager
RegisteredServiceProvider<SyAuthApi> provider =
    Bukkit.getServicesManager().getRegistration(SyAuthApi.class);
SyAuthApi api = provider.getProvider();

// Query authentication state
boolean authenticated = api.isAuthenticated(player);

// Listen to authentication events
@EventHandler
public void onAuth(PlayerAuthenticatedEvent event) {
    Player player = event.getPlayer();
    AuthMethod method = event.getMethod(); // LOGIN, REGISTER, or FORCED
}
```

## Documentation

- [Configuration Reference](docs/CONFIGURATION.md)
- [Architecture & Threading Model](docs/ARCHITECTURE.md)
- [Security Specifications](docs/SECURITY.md)
- [Manual Verification Checklist](docs/MANUAL_TESTS.md)

## Building

```powershell
.\gradlew.bat build
```

