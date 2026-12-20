#!/usr/bin/env bash
# Headless Velocity smoke test: starts Velocity 4.4.1 with YuhaSkins (SQLite,
# single-process config) and runs the proxy console command.
#
# Usage: scripts/smoke/run-velocity.sh [velocity-version]
set -euo pipefail

MC_VERSION="${1:-4.4.1}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
RUNTIME="$ROOT/test-runtime/velocity-$MC_VERSION"
PLUGIN_JAR="$ROOT/platform/velocity/build/libs/YuhaSkins-Velocity-1.0.0.jar"

[ -f "$PLUGIN_JAR" ] || { echo "Build first: ./gradlew :platform:velocity:shadowJar" >&2; exit 1; }

mkdir -p "$RUNTIME/plugins/yuhaskins" "$RUNTIME/logs"

if [ ! -f "$RUNTIME/velocity.jar" ]; then
  echo "[smoke] downloading Velocity $MC_VERSION ..."
  BUILD_JSON="$(curl -sf "https://fill.papermc.io/v3/projects/velocity/versions/$MC_VERSION/builds?limit=1")"
  URL="$(echo "$BUILD_JSON" | python3 -c "
import json,sys
d=json.load(sys.stdin)
print(d[0]['downloads']['server:default']['url'])
")"
  curl -sfL -o "$RUNTIME/velocity.jar" "$URL"
fi

cp "$PLUGIN_JAR" "$RUNTIME/plugins/YuhaSkins-Velocity-1.0.0.jar"

cat > "$RUNTIME/velocity.toml" <<'EOF'
bind = "127.0.0.1:25580"
motd = "YuhaSkins velocity smoke"
show-max-players = 10
online-mode = false
player-info-forwarding-mode = "modern"
forwarding.secret-file = "forwarding.secret"
server-listeners = []
EOF

cat > "$RUNTIME/plugins/yuhaskins/config.yml" <<'EOF'
apply-on-login:
  enabled: true
  timeout-millis: 1500
sync:
  enabled: true
database:
  type: sqlite
  table-prefix: "ys_"
  sqlite:
    file: "data/yuhaskins.db"
  pool:
    maximum-pool-size: 2
    minimum-idle: 1
EOF

# Velocity 4.4.x requires Java 25; CI exports JAVA_HOME_25_X64.
JAVA_CMD="${JAVA_BIN:-java}"
if [ -n "${JAVA_HOME_25_X64:-}" ]; then JAVA_CMD="$JAVA_HOME_25_X64/bin/java"; fi
echo "[smoke] using java: $JAVA_CMD ($("$JAVA_CMD" -version 2>&1 | head -1))"

echo "[smoke] starting Velocity $MC_VERSION (headless)..."
cd "$RUNTIME"
set +e
{
  while [ ! -f logs/latest.log ] || ! grep -qE "Listening on|Started" logs/latest.log 2>/dev/null; do sleep 1; done
  sleep 5
  echo "yuhaskins status"
  sleep 5
  echo "end"
} | timeout 240 "$JAVA_CMD" -Xms128M -Xmx256M -jar velocity.jar > console.log 2>&1
EXIT=$?
set -e

echo "[smoke] velocity exit code: $EXIT"
echo "=== YuhaSkins log lines ==="
grep -iE "yuhaskins|YuhaSkins" logs/latest.log console.log 2>/dev/null | head -30

FAIL=0
for needle in "YuhaSkins Velocity" "storage ready" "available: true"; do
  if ! grep -q "$needle" logs/latest.log console.log 2>/dev/null; then
    echo "[smoke] MISSING: $needle"
    FAIL=1
  fi
done

if [ "$FAIL" = "0" ]; then
  echo "[smoke] PASS (velocity $MC_VERSION)"
else
  echo "[smoke] FAIL (velocity $MC_VERSION) — see $RUNTIME/console.log"
fi
exit $FAIL
