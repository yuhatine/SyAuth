# Compatibility Matrix

This document tracks tested and verified Paper runtime versions for SyAuth.

| Paper version | Java | Result | Date | Notes |
| --- | --- | --- | --- | --- |
| 1.18.2 | 17 | not tested | - | - |
| 1.20.4 | 17 | not tested | - | - |
| 1.21.11 | 21 | not tested | - | - |
| 26.1.2 | 25 | not tested | - | - |

## Stage 0 manual checks

The owner should verify the runtime behavior with an actual Minecraft client using these steps:

1. **Clean startup & client connection**:
   - Start a test server (`.\gradlew.bat run118`, `run121`, or `run26`) with a default, valid `config.yml`.
   - Confirm in the console that the plugin enables without warnings or errors.
   - Connect with a Minecraft client and verify connection is accepted.

2. **Fail-closed guard verification**:
   - Stop the server.
   - Edit `plugins/SyAuth/config.yml` (or the server's working directory config) to introduce an invalid value: `hashing.memory-kib: 1`.
   - Start the server.
   - Confirm in the server log:
     - The configuration validation error is reported at SEVERE: `hashing.memory-kib: must be at least 8192`.
     - The log indicates fail-closed mode: `SyAuth is operating in FAIL-CLOSED guard mode. All logins will be refused.`
   - Attempt to connect with a Minecraft client and confirm the connection is refused with the generic message: `Authentication service is currently unavailable. Please try again later.`.

3. **Restoration**:
   - Restore `hashing.memory-kib` to a valid value (e.g. `19456`).
   - Restart the server and confirm normal startup.
