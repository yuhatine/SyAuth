#!/usr/bin/env bash
# Boots a real Paper server with the built SyAuth jar and asserts a clean enable.
#
# Usage: scripts/paper-compat-test.sh <minecraft-version> <syauth-jar> [work-dir]
#
# - Resolves the latest Paper build for the requested version through the public
#   fill.papermc.io v3 API (exact version, or latest stable patch of e.g. "26.1").
# - Requires NO Floodgate installation: verifies the Java-only server path,
#   including the single clear "Floodgate is not installed" warning.
# - Exits non-zero if the server does not reach "Done", if SyAuth fails to enable,
#   or if the plugin enters its fail-closed guard.
set -euo pipefail

if [ "$#" -lt 2 ]; then
  echo "usage: $0 <minecraft-version> <syauth-jar> [work-dir]" >&2
  exit 2
fi

MC_VERSION="$1"
PLUGIN_JAR="$2"
WORK_DIR="${3:-./compat-run/${MC_VERSION}}"
BOOT_TIMEOUT_SECONDS="${BOOT_TIMEOUT_SECONDS:-240}"

if [ ! -f "$PLUGIN_JAR" ]; then
  echo "plugin jar not found: $PLUGIN_JAR" >&2
  exit 2
fi

mkdir -p "$WORK_DIR/server/plugins"
SERVER_DIR="$WORK_DIR/server"
LOG_FILE="$WORK_DIR/server.log"

echo "==> Resolving Paper ${MC_VERSION}"
read -r RESOLVED_VERSION BUILD_ID DOWNLOAD_URL < <(
  python3 - "$MC_VERSION" <<'PY'
import json, sys, urllib.request

requested = sys.argv[1]
base = "https://fill.papermc.io/v3/projects/paper"

def get_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": "SyAuth-compat-test/1.0"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)

resolved = requested
try:
    builds = get_json(f"{base}/versions/{requested}/builds")
    if not isinstance(builds, list) or not builds:
        raise ValueError("empty build list")
except Exception:
    # Fall back to the latest stable patch for family versions such as "26.1".
    data = get_json(base)
    candidates = []
    for family, versions in data.get("versions", {}).items():
        if family == requested or family.startswith(requested + "."):
            for v in versions:
                if any(tag in v for tag in ("-rc", "-pre", "-snapshot")):
                    continue
                candidates.append(v)
    if not candidates:
        print(f"no Paper versions found for {requested}", file=sys.stderr)
        sys.exit(1)
    resolved = candidates[0]
    builds = get_json(f"{base}/versions/{resolved}/builds")

latest = builds[-1]
download = latest["downloads"]["server:default"]
print(resolved, latest["id"], download["url"])
PY
)

echo "==> Paper ${MC_VERSION} -> ${RESOLVED_VERSION} (build ${BUILD_ID})"
if [ ! -s "$SERVER_DIR/paper.jar" ]; then
  curl -fsSL --retry 3 -o "$SERVER_DIR/paper.jar" "$DOWNLOAD_URL"
fi

echo "eula=true" > "$SERVER_DIR/eula.txt"
cat > "$SERVER_DIR/server.properties" <<'PROPS'
online-mode=false
level-type=minecraft\:flat
spawn-protection=0
max-players=5
motd=SyAuth compatibility test
PROPS

cp -f "$PLUGIN_JAR" "$SERVER_DIR/plugins/"

echo "==> Booting server (timeout ${BOOT_TIMEOUT_SECONDS}s)"
(
  cd "$SERVER_DIR"
  exec timeout "${BOOT_TIMEOUT_SECONDS}s" java -Xms512M -Xmx1G -jar paper.jar nogui
) > "$LOG_FILE" 2>&1 &
SERVER_PID=$!

cleanup() {
  kill "$SERVER_PID" 2>/dev/null || true
  wait "$SERVER_PID" 2>/dev/null || true
}
trap cleanup EXIT

BOOTED=0
for _ in $(seq 1 "$BOOT_TIMEOUT_SECONDS"); do
  if grep -q 'Done (' "$LOG_FILE" 2>/dev/null; then
    BOOTED=1
    break
  fi
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    break
  fi
  sleep 1
done

if [ "$BOOTED" -ne 1 ]; then
  echo "FAIL: server did not reach 'Done' for Paper ${RESOLVED_VERSION}" >&2
  tail -n 80 "$LOG_FILE" >&2 || true
  exit 1
fi

fail() {
  echo "FAIL: $1" >&2
  grep -E "SyAuth|Floodgate|FAIL-CLOSED|SEVERE" "$LOG_FILE" >&2 || true
  exit 1
}

grep -q "Runtime requirements OK" "$LOG_FILE" || fail "runtime requirements check did not pass"
grep -q "SyAuth .* enabled on .*${RESOLVED_VERSION}" "$LOG_FILE" || fail "SyAuth enable line missing"
grep -q "Floodgate is not installed" "$LOG_FILE" || fail "missing Floodgate absence warning"

DIALOG_MODE="unknown"
if grep -q "Native authentication dialogs enabled" "$LOG_FILE"; then
  DIALOG_MODE="native"
elif grep -q "Native Dialog API unavailable" "$LOG_FILE"; then
  DIALOG_MODE="chat-fallback"
else
  fail "dialog availability line missing"
fi

case "${RESOLVED_VERSION}" in
  1.21.4|1.21.5|1.21.6) EXPECTED_DIALOGS="chat-fallback" ;;
  *) EXPECTED_DIALOGS="native" ;;
esac
if [ "$DIALOG_MODE" != "$EXPECTED_DIALOGS" ]; then
  fail "expected dialogs=${EXPECTED_DIALOGS} on ${RESOLVED_VERSION} but detected ${DIALOG_MODE}"
fi

if grep -q "FAIL-CLOSED" "$LOG_FILE"; then
  fail "plugin entered fail-closed guard"
fi

echo "PASS: SyAuth enabled on Paper ${RESOLVED_VERSION} (build ${BUILD_ID}, Java $(java -version 2>&1 | head -n1 | sed 's/.*"\(.*\)".*/\1/'), dialogs=${DIALOG_MODE})"
