# Third-Party Notices

This project incorporates third-party software and data components subject to the following license notices.

---

## 0. Upstream project: SwiftLogin

- Project Source: https://github.com/omnifyproject/SwiftLogin
- Copyright: omnifyproject (original authors, see git history and `AGENTS.md`)
- License: **No license file is provided by the upstream repository.** SyAuth preserves the
  upstream source structure, git history, authorship, and agent rules unchanged. Redistributing
  this derivative requires the original copyright holder's authorization; see `PLAN.md` §0.

---

## 0.1 FloodPass (reference implementation)

- Project Source: https://github.com/Dalict/FloodPass
- Copyright (c) 2026 Dalict
- License: MIT License

SyAuth's Bedrock auto-authentication was designed after studying FloodPass: its Floodgate identity
gate (`FloodgateApi.isFloodgateId` / `isFloodgatePlayer` as the sole proof of Bedrock identity),
its `catch (Throwable)` fail-closed handling around every Floodgate call, its `SecureRandom`
credential generation approach, and its reasoning about username-collision / account-takeover
vectors. FloodPass's AuthMe-specific integration was **not** reused — SyAuth implements the
behavior against its own account, session, and persistence layers. No FloodPass source file is
copied verbatim into this repository.

MIT License text:

```
MIT License

Copyright (c) 2026 Dalict

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

## 0.2 Floodgate API

- Project Source: https://github.com/GeyserMC/Floodgate
- Artifact: `org.geysermc.floodgate:api` (compile-time only; provided by the Floodgate plugin at
  runtime, never bundled into the SyAuth jar)
- Copyright (c) 2019-2022 GeyserMC
- License: MIT License

Floodgate is an optional runtime dependency. SyAuth only compiles against the Floodgate API
interfaces; no Floodgate code is redistributed in this repository or its artifacts.

MIT License text:

```
MIT License

Copyright (c) 2019-2022 GeyserMC

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

## 0.3 HikariCP

- Component: connection pooling (`com.zaxxer:HikariCP:6.3.0`), shaded and relocated to
  `com.syauth.libs.hikari` inside the SyAuth artifacts.
- Project Source: https://github.com/brettwooldridge/HikariCP
- License: Apache License, Version 2.0 — full text: https://www.apache.org/licenses/LICENSE-2.0.txt

## 0.4 MySQL Connector/J

- Component: MySQL/MariaDB JDBC driver (`com.mysql:mysql-connector-j:9.7.0`), shaded and relocated
  to `com.syauth.libs.mysql` inside the SyAuth artifacts.
- Project Source: https://dev.mysql.com/downloads/connector/j/
- License: The GNU General Public License, v2 with Universal FOSS Exception, v1.0
  (https://www.mysql.com/legal/opensource/)
- Note: distributed in unmodified form; see the MySQL Connector/J `LICENSE` file in the Maven
  distribution for the complete terms.

## 0.5 snakeyaml

- Component: YAML parser used by the Velocity module (`org.yaml:snakeyaml:2.3`), shaded and
  relocated to `com.syauth.libs.snakeyaml`.
- Project Source: https://github.com/snakeyaml/snakeyaml
- License: Apache License, Version 2.0 — full text: https://www.apache.org/licenses/LICENSE-2.0.txt

## 0.5.1 sqlite-jdbc

- Component: SQLite JDBC driver (`org.xerial:sqlite-jdbc:3.53.4.0`) bundled **only** in the Velocity
  artifact (Paper provides its own copy at runtime).
- Project Source: https://github.com/xerial/sqlite-jdbc
- License: Apache License, Version 2.0 — full text: https://www.apache.org/licenses/LICENSE-2.0.txt

## 0.6 Velocity API

- Component: `com.velocitypowered:velocity-api:4.4.1`, **compile-time only** in the Velocity
  module; provided by the Velocity proxy at runtime and never redistributed.
- Project Source: https://github.com/PaperMC/Velocity
- License: GPL-3.0 (the Velocity server project). SyAuth's Velocity module compiles against the
  API and does not incorporate Velocity sources.

---

## 1. SecLists - 10k Most Common Passwords

- Component: `Passwords/Common-Credentials/10k-most-common.txt`
- Project Source: https://github.com/danielmiessler/SecLists
- License: MIT License
- Date Retrieved: 2026-10-21

Full License Text:

```
MIT License

Copyright (c) 2018 Daniel Miessler

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

## 2. Legion of the Bouncy Castle

- Component: Bouncy Castle Crypto APIs (`org.bouncycastle:bcprov-jdk18on`)
- Project Source: https://www.bouncycastle.org
- License: Bouncy Castle Licence (MIT-style)

Full License Text:

```
Copyright (c) 2000-2023 The Legion of the Bouncy Castle Inc. (https://www.bouncycastle.org)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
