# Compatibility Matrix

SyAuth targets **Paper 1.21.4 through Paper 26.4** as one unified JAR.

## Tested versions

Boot-tested with `scripts/paper-compat-test.sh`: a real Paper server is downloaded for each
version, SyAuth is installed, the server is booted headless, and the boot must show
`Runtime requirements OK`, the `SyAuth ... enabled` line, and the single Floodgate-absence warning —
with no fail-closed guard entry. The same script is wired into the `Paper Compatibility` GitHub
Actions workflow; the results below are from local verification runs (Java 25). CI additionally
runs 1.21.x on Java 21.

| Paper version | Build tested | Server Java | Result | Dialogs |
|---|---|---|---|---|
| 1.21.4 | 1 (2024-12-05) | 21 (CI) / 25 (local run) | **PASS** | chat fallback |
| 1.21.9 | 37 | 21 (CI) / 25 (local run) | **PASS** | native |
| 1.21.11 | 34 | 21 (CI) / 25 (local run) | **PASS** | native |
| 26.1 | resolved to 26.1.2 (build 2) | 25 | **PASS** | native |
| 26.2 | 10 | 25 | **PASS** | native |
| 26.3 | 3 | 25 | **PASS** | native |
| 26.4 | 50 | 25 | **PASS** | native |

The boot check asserts the per-version dialog expectation (chat fallback on 1.21.4–1.21.6, native
dialogs on 1.21.7+), so an unexpected API change fails the compatibility job instead of silently
degrading. MySQL-backed startup was additionally verified on Paper 1.21.4
(`Storage backend: MYSQL (schema initialized, pool of 4)`).

Intermediate 1.21.x releases (1.21.5, 1.21.6, 1.21.7, 1.21.8, 1.21.10) are not individually booted
and are documented as **theoretically compatible, untested**.

## Theoretically compatible (untested)

- Paper 26.4.x patch releases beyond the tested build
- Purpur, Pufferfish, and other Paper forks (API-compatible)
- Paper 1.18.2 – 1.20.x (still within the upstream compatibility contract and still what the build
  compiles against, but outside the supported range of this fork)

## Not supported

- Spigot and CraftBukkit — SyAuth refuses to enable with a clear message
- Any server that does not expose the Paper API surface used by `RuntimeRequirements.check()`

## Java runtime requirements

| Paper | Server Java | SyAuth bytecode |
|---|---|---|
| 1.21.4 – 1.21.x | 21 | 17 (`options.release = 17`) |
| 26.x | 25 | 17 |

SyAuth's bytecode target stays at 17 (upstream contract) so the same artifact loads on all
supported runtimes.

## Build tooling notes (Paper 26.1+)

Paper retired the legacy plugin reobfuscation workflow beginning with Minecraft 26.1. This does
not affect SyAuth:

- SyAuth is API-only. It references no NMS, no `org.bukkit.craftbukkit`, and no server internals,
  so there is nothing to remap between Mojang mappings and reobfuscated output.
- The single JAR is loaded directly by 1.21.4 through 26.4; the CI boot matrix verifies this per
  version instead of relying on the old remapping pipeline.
- `paperweight` is intentionally not used. The build is plain Gradle (`libs.versions.toml` with
  exact pinned versions), compiled against `io.papermc.paper:paper-api:1.18.2-R0.1-SNAPSHOT` to
  guarantee no API newer than 1.18.2 slips in.

## Velocity

- Velocity module artifact targets **Java 25** and compiles against Velocity API 4.4.1.
- Verified locally: the Velocity module builds and its tests run in CI (build matrix). A live
  multi-server proxy run is documented in `MANUAL_TESTS.md` §23 (requires a real network).
- Velocity 3.x is not targeted.

## Native dialogs

| Paper version | Dialog API | SyAuth behavior |
|---|---|---|
| 1.21.4, 1.21.5, 1.21.6 | absent | chat prompts + commands (verified in boot matrix) |
| 1.21.7 – 1.21.11 | present | native dialogs (verified on 1.21.9 and 1.21.11) |
| 26.1 – 26.4 | present | native dialogs (verified on 26.4; 26.1–26.3 pass the same boot check) |

The Dialog API is accessed only through runtime reflection isolated in `DialogSupport`; the Paper
1.18.2 compile contract is unchanged and no unsupported API is called on older versions.

## Optional dependency compatibility

- Floodgate 2.x API (`org.geysermc.floodgate:api:2.2.4-SNAPSHOT`) is compile-only; any Floodgate
  2.x that provides `FloodgateApi.isFloodgateId` / `isFloodgatePlayer` works. Floodgate's own
  compatibility with the running Paper version is Floodgate's concern; SyAuth degrades safely when
  Floodgate is absent.

## Folia

SyAuth is not Folia-enabled (`folia-supported` is not declared; the scheduler adapter uses
Bukkit's scheduler). FloodPass's Folia entity-scheduler reflection trick was deliberately not
adopted because it would be dead code on a non-Folia server. Bedrock auto-authentication performs
all work on the main thread or on SyAuth's own executor threads and hops back to the main thread
through `SchedulerAdapter`, which is exactly what Folia compatibility would require later.
