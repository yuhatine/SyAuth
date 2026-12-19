# SyAuth Bot Simulator (`botsim`)

A lightweight simulation script built with [Mineflayer](https://github.com/PrismarineJS/mineflayer) to stress-test and evaluate SyAuth's anti-bot protections, heuristics, captcha challenges, and automatic attack-mode transitions on Paper servers.

> [!WARNING]
> **LEGAL AND ETHICAL NOTICE**:
> This tool is strictly intended for local performance testing and security benchmarking on development servers **that you own and operate**.
> Never run this tool against servers without explicit written authorization from the server owner. Unauthorized flooding or stress testing against third-party servers is illegal and violates terms of service.

---

## Prerequisites
- **Node.js**: v18.0.0 or later (v24 LTS recommended)
- **Local Minecraft Paper Server** running SyAuth in offline mode (`online-mode=false` in `server.properties`).

---

## Installation
Navigate to this directory and install the pinned dependencies:

```bash
cd tools/botsim
npm install
```

---

## Usage

### Default Run (30 bots over 5 seconds)
Spawns 30 bots (`Bot_1` to `Bot_30`) targeting `127.0.0.1:25565` with ~166ms delay between connections:

```bash
node index.js
```

### Configurable Options

| Flag | Default | Description |
|---|---|---|
| `--host <address>` | `127.0.0.1` | Target server IP or hostname (use your server LAN address to test IP heuristics) |
| `--port <port>` | `25565` | Target Minecraft server port |
| `--count <number>` | `30` | Total number of bots to connect |
| `--delay <ms>` | `166` | Milliseconds delay between consecutive bot join attempts |
| `--name <template>` | `Bot_{n}` | Username template (`{n}` replaced with sequential index) |

### Examples

**Simulate an aggressive 50-bot flood to trigger Attack Mode:**
```bash
node index.js --host 192.168.1.50 --port 25565 --count 50 --delay 100 --name Flood_{n}
```

**Test series name detection (`NameSeriesTracker`):**
```bash
node index.js --host 192.168.1.50 --count 10 --delay 500 --name Bot_{n}
```

---

## Output and Log Format
Each bot logs its status:
- `[+] Bot_1 connected successfully.` (Passed pre-login and joined world)
- `[x] Bot_2 was KICKED: {"text":"..."}` (Refused at pre-login or kicked by anti-bot verification)
- A final summary table is printed with total attempts, successful connections, kicks, and aggregated kick reasons.
