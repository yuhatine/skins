#!/usr/bin/env bash
# Headless Paper smoke test: downloads a Paper build, installs YuhaSkins and a
# PacketEvents plugin, starts the server, runs console commands and asserts the
# plugin enabled cleanly.
#
# Usage: scripts/smoke/run-paper.sh <minecraft-version> [paper-build]
#   e.g. scripts/smoke/run-paper.sh 1.21.11
#        scripts/smoke/run-paper.sh 26.4.1
set -euo pipefail

MC_VERSION="${1:-1.21.11}"
PROJECT="${SERVER_PROJECT:-paper}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
RUNTIME="$ROOT/test-runtime/$PROJECT-$MC_VERSION"
PLUGIN_JAR="$ROOT/platform/paper/build/libs/YuhaSkins-Paper-1.0.0.jar"
DRIVER_JAR="$ROOT/test-driver/build/libs/test-driver-1.0.0.jar"

[ -f "$PLUGIN_JAR" ] || { echo "Build first: ./gradlew :platform:paper:shadowJar" >&2; exit 1; }
[ -f "$DRIVER_JAR" ] || { echo "Build first: ./gradlew :test-driver:jar" >&2; exit 1; }

mkdir -p "$RUNTIME/plugins" "$RUNTIME/logs"

# --- download Paper jar via Fill API v3 (v2 api.papermc.io is sunset) ---
if [ ! -f "$RUNTIME/paper.jar" ]; then
  echo "[smoke] downloading $PROJECT $MC_VERSION ..."
  BUILD_JSON="$(curl -sf "https://fill.papermc.io/v3/projects/$PROJECT/versions/$MC_VERSION/builds?limit=1")"
  URL="$(echo "$BUILD_JSON" | python3 -c "
import json,sys
d=json.load(sys.stdin)
build=d[0]
print(build['downloads']['server:default']['url'])
")"
  SHA="$(echo "$BUILD_JSON" | python3 -c "
import json,sys
print(json.load(sys.stdin)[0]['downloads']['server:default']['checksums']['sha256'])
")"
  curl -sfL -o "$RUNTIME/paper.jar" "$URL"
  echo "$SHA  $RUNTIME/paper.jar" | sha256sum -c -
fi

cp "$PLUGIN_JAR" "$DRIVER_JAR" "$RUNTIME/plugins/"

# PacketEvents is bundled inside YuhaSkins (no external PacketEvents plugin needed).

cd "$RUNTIME"
cat > eula.txt <<'EOF'
eula=true
EOF
cat > server.properties <<'EOF'
online-mode=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
view-distance=2
simulation-distance=2
allow-nether=false
motd=YuhaSkins smoke test
EOF
mkdir -p plugins/YuhaSkins
cat > plugins/YuhaSkins/database.yml <<'EOF'
database:
  type: sqlite
  table-prefix: "ys_"
  sqlite:
    file: "data/yuhaskins.db"
EOF

echo "[smoke] starting $PROJECT $MC_VERSION (headless)..."
rm -f logs/latest.log
set +e
# Feed console commands after the server reports "Done".
{
  while [ ! -f logs/latest.log ] || ! grep -q "Done (" logs/latest.log 2>/dev/null; do sleep 1; done
  sleep 5
  echo "skin help"
  sleep 3
  echo "skin admin cache clear"
  sleep 2
  echo "skin admin reload"
  sleep 2
  echo "skin admin database status"
  sleep 3
  echo "skin info"
  sleep 3
  echo "stop"
} | timeout 420 java -Xms256M -Xmx512M -jar paper.jar --nogui > console.log 2>&1
EXIT=$?
set -e

echo "[smoke] server exit code: $EXIT"
LOG="$RUNTIME/logs/latest.log"
echo "=== YuhaSkins log lines ==="
grep -iE "yuhaskins|YuhaSkins" "$LOG" console.log 2>/dev/null | grep -vE "^\s*$" | head -40

FAIL=0
for needle in "YuhaSkins enabled" "Storage ready" "DRIVER: PASS"; do
  if ! grep -q "$needle" logs/latest.log console.log 2>/dev/null; then
    echo "[smoke] MISSING: $needle"
    FAIL=1
  fi
done
if grep -qE "SEVERE.*cv\.yuhatine\.skins|Exception in thread .*" logs/latest.log 2>/dev/null; then
  echo "[smoke] FOUND SEVERE/EXCEPTION from YuhaSkins"
  grep -E "SEVERE.*cv\.yuhatine\.skins|Exception in thread .*" logs/latest.log | head -10
  FAIL=1
fi

# SQLite database created + migrated?
DB="$RUNTIME/plugins/YuhaSkins/data/yuhaskins.db"
if [ -f "$DB" ]; then
  echo "[smoke] sqlite database created ($(du -h "$DB" | cut -f1))"
else
  echo "[smoke] MISSING database file at $DB"
  FAIL=1
fi
if grep -q "available: true | schema: 1" logs/latest.log; then
  echo "[smoke] database status command reports available=true schema=1"
else
  echo "[smoke] database status command did not report a healthy storage"
  FAIL=1
fi

if [ "$FAIL" = "0" ]; then
  echo "[smoke] PASS ($PROJECT $MC_VERSION)"
else
  echo "[smoke] FAIL ($PROJECT $MC_VERSION) — see $RUNTIME/console.log"
fi
exit $FAIL
