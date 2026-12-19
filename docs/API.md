# Public Developer API

SyAuth exposes a public Java API from the `api` module (package `com.syauth.api`, compiled against
`paper-api`). It is registered with Bukkit's `ServicesManager` and through a static provider.

## Access

```java
// Static provider (throws IllegalStateException when SyAuth is disabled or fail-closed)
SyAuthApi api = SyAuthProvider.get();

// ServicesManager
RegisteredServiceProvider<SyAuthApi> registration =
    Bukkit.getServicesManager().getRegistration(SyAuthApi.class);
SyAuthApi api = registration.getProvider();
```

## Methods

| Method | Description |
|---|---|
| `boolean isAuthenticated(Player player)` | Whether the online player is currently authenticated. |
| `boolean isAuthenticated(String name)` | Whether the player with that username is authenticated. |
| `CompletableFuture<Boolean> isRegistered(String name)` | Whether an account exists in storage. |
| `CompletableFuture<Boolean> isBedrockAccount(String name)` | Whether the account is bound to a verified Bedrock identity. |

## Events

### `PlayerAuthenticatedEvent`

Fired synchronously on the main thread right after a player becomes authenticated. Not
cancellable.

```java
@EventHandler
public void onAuthenticated(PlayerAuthenticatedEvent event) {
    Player player = event.getPlayer();
    AuthMethod method = event.getMethod();
    boolean viaFloodgate = event.isBedrock();
}
```

`AuthMethod` values:

| Constant | Trigger |
|---|---|
| `LOGIN` | `/login <password>` |
| `REGISTER` | `/register <password> [confirm]` |
| `FORCED` | `/syauth forcelogin` |
| `SESSION` | Automatic session restore from IP |
| `BEDROCK_AUTO_LOGIN` | Floodgate-verified Bedrock player with an existing account |
| `BEDROCK_AUTO_REGISTER` | Floodgate-verified Bedrock player auto-registered with generated credentials |

Third-party plugins can therefore tell whether a player authenticated through Floodgate, and
whether their account was auto-registered, using only this event.

## Migrating integrators from SwiftLogin

| SwiftLogin | SyAuth |
|---|---|
| `com.swiftlogin.api.SwiftLoginApi` | `com.syauth.api.SyAuthApi` |
| `com.swiftlogin.api.SwiftLoginProvider.get()` | `com.syauth.api.SyAuthProvider.get()` |
| `com.swiftlogin.api.event.PlayerAuthenticatedEvent` | `com.syauth.api.event.PlayerAuthenticatedEvent` (same name in a new package) |
| `AuthMethod.SESSION` etc. | same constants plus `BEDROCK_AUTO_LOGIN`, `BEDROCK_AUTO_REGISTER` |

The `servicesManager` registration key is the new interface class, so both old and new APIs cannot
be served simultaneously; a plugin must recompile against `com.syauth.api`.

## Threading contract

- All API methods are safe to call from any thread.
- `PlayerAuthenticatedEvent` is dispatched on the main thread.
- `isRegistered` / `isBedrockAccount` return futures that complete on the storage executor.
