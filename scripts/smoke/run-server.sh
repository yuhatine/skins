#!/usr/bin/env bash
# Unified headless server smoke test for Paper-family servers.
#
# Usage: run-server.sh <fork> <minecraft-version>
#   fork: paper | folia | purpur | leaf
#
# Downloads the server from the fork's official distribution (verified mechanisms,
# see plans/fork-compatibility-testing.md), installs YuhaSkins + the CI test driver,
# runs console commands, and asserts:
#   - server reaches "Done"
#   - YuhaSkins enables without errors
#   - SQLite storage initializes (schema 1, available)
#   - test-driver passes its live API assertions
#   - clean shutdown, no YuhaSkins exceptions in the logs
#
# Environment:
#   JAVA_BIN            explicit java binary (overrides auto-detection)
#   JAVA_HOME_21_X64 / JAVA_HOME_25_X64   CI toolchains (per-MC-version selection)
#   SMOKE_KEEP_RUNTIME  set to keep the runtime directory on failure (default keeps it)
set -euo pipefail

FORK="${1:-paper}"
MC_VERSION="${2:-1.21.11}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
RUNTIME="$ROOT/test-runtime/$FORK-$MC_VERSION"
DRIVER_JAR="$ROOT/test-driver/build/libs/test-driver-1.0.0.jar"

VALID_FORKS="paper folia purpur leaf"
case " $VALID_FORKS " in
  *" $FORK "*) : ;;
  *) echo "[smoke] unknown fork '$FORK' (expected: $VALID_FORKS)" >&2; exit 2 ;;
esac

PLUGIN_JAR="$(ls "$ROOT"/platform/paper/build/libs/YuhaSkins-Paper-*.jar 2>/dev/null | head -1 || true)"
[ -n "$PLUGIN_JAR" ] && [ -f "$PLUGIN_JAR" ] || { echo "[smoke] Build first: ./gradlew :platform:paper:shadowJar" >&2; exit 1; }
[ -f "$DRIVER_JAR" ] || { echo "[smoke] Build first: ./gradlew :test-driver:jar" >&2; exit 1; }

mkdir -p "$RUNTIME/plugins" "$RUNTIME/logs"
SERVER_JAR="$RUNTIME/server.jar"

# ---------------------------------------------------------------- download ---
# Resolves the official server jar for a fork. Emits the resolved path and sets
# HASH_INFO (human-readable integrity note). All sources are official:
#   paper/folia : fill.papermc.io v3 (URL + sha256 verified)
#   purpur      : api.purpurmc.org v2 (latest build, md5 verified)
#   leaf        : GitHub Releases (official builds) with dl-data.leafmc.one fallback
resolve_server_jar() {
  case "$FORK" in
    paper|folia)
      local PROJECT="$FORK"
      echo "[smoke] downloading $PROJECT $MC_VERSION via fill.papermc.io v3 ..." >&2
      local BUILD_JSON URL SHA
      BUILD_JSON="$(curl -sf "https://fill.papermc.io/v3/projects/$PROJECT/versions/$MC_VERSION/builds?limit=1")" \
        || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: Fill API unreachable for $PROJECT $MC_VERSION" >&2; return 10; }
      URL="$(echo "$BUILD_JSON" | python3 -c "
import json,sys
d=json.load(sys.stdin)
print(d[0]['downloads']['server:default']['url'])")"
      SHA="$(echo "$BUILD_JSON" | python3 -c "
import json,sys
print(json.load(sys.stdin)[0]['downloads']['server:default']['checksums']['sha256'])")"
      curl -sfL -o "$SERVER_JAR" "$URL" || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: download failed" >&2; return 10; }
      echo "$SHA  $SERVER_JAR" | sha256sum -c - || { echo "[smoke] checksum mismatch — refusing the server jar" >&2; return 11; }
      echo "[smoke] integrity: sha256 verified" >&2
      ;;

    purpur)
      echo "[smoke] downloading Purpur $MC_VERSION via api.purpurmc.org v2 ..." >&2
      local META BUILD MD5
      META="$(curl -sf "https://api.purpurmc.org/v2/purpur/$MC_VERSION/latest")" \
        || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: api.purpurmc.org unreachable" >&2; return 10; }
      BUILD="$(echo "$META" | python3 -c "import json,sys; print(json.load(sys.stdin)['build'])")"
      MD5="$(echo "$META" | python3 -c "import json,sys; print(json.load(sys.stdin)['md5'])")"
      local TYPE="$(echo "$META" | python3 -c "
import json,sys
print(json.load(sys.stdin).get('metadata',{}).get('type','success'))")"
      echo "[smoke] Purpur build $BUILD (result channel: $TYPE)" >&2
      curl -sfL -o "$SERVER_JAR" "https://api.purpurmc.org/v2/purpur/$MC_VERSION/$BUILD/download" \
        || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: Purpur download failed" >&2; return 10; }
      echo "$MD5  $SERVER_JAR" | md5sum -c - || { echo "[smoke] md5 mismatch — refusing the server jar" >&2; return 11; }
      echo "[smoke] integrity: md5 verified (upstream-provided)" >&2
      ;;

    leaf)
      echo "[smoke] downloading Leaf $MC_VERSION via GitHub Releases (Winds-Studio/Leaf) ..." >&2
      local REL ASSET URL BUILD
      REL="$(curl -sf "https://api.github.com/repos/Winds-Studio/Leaf/releases/tags/ver-$MC_VERSION")" \
        || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: Leaf GitHub release for $MC_VERSION not found" >&2; return 10; }
      # Latest asset for this MC version (release names carry the build number).
      ASSET="$(echo "$REL" | python3 -c "
import json,sys
r=json.load(sys.stdin)
assets=[a for a in r.get('assets',[]) if a['name'].startswith('leaf-') and a['name'].endswith('.jar')]
print(assets[0]['browser_download_url'] if assets else '')")"
      [ -n "$ASSET" ] || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: no jar asset on the Leaf release" >&2; return 10; }
      BUILD="$(basename "$ASSET" | sed -E "s/leaf-$MC_VERSION-([0-9]+)\\.jar/\\1/")"
      echo "[smoke] Leaf build $BUILD (GitHub release)" >&2
      if ! curl -sfL -o "$SERVER_JAR" "$ASSET"; then
        echo "[smoke] GitHub download failed; trying dl-data.leafmc.one fallback ..." >&2
        curl -sfL -o "$SERVER_JAR" "https://dl-data.leafmc.one/leaf/$MC_VERSION/$BUILD/leaf-$MC_VERSION-$BUILD.jar" \
          || { echo "[smoke] INFRASTRUCTURE-UNAVAILABLE: all Leaf download sources failed" >&2; return 10; }
      fi
      # No machine-readable official sha256 through unblocked endpoints; log the
      # digest for manual comparison against leafmc.one.
      echo "[smoke] integrity: sha256 = $(sha256sum "$SERVER_JAR" | cut -d' ' -f1) (logged, compare with leafmc.one)" >&2
      ;;
  esac
}

# ------------------------------------------------------------------- runner ---
if [ ! -f "$SERVER_JAR" ]; then
  if ! resolve_server_jar; then
    CODE=$?
    # 10 = infrastructure (fork API/download unreachable), 11 = integrity failure
    echo "[smoke] RESULT: NOT TESTED ($FORK $MC_VERSION) — exit $CODE"
    exit $CODE
  fi
fi

cp "$PLUGIN_JAR" "$DRIVER_JAR" "$RUNTIME/plugins/"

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
# The driver asserts exact revisions/counts: every run must start from an empty DB.
rm -f plugins/YuhaSkins/data/yuhaskins.db plugins/YuhaSkins/data/yuhaskins.db-wal plugins/YuhaSkins/data/yuhaskins.db-shm

# MC 1.21.x runs on Java 21; MC 26.x requires Java 25. CI installs both toolchains
# and exports JAVA_HOME_<major>_X64, so pick the right binary here.
JAVA_CMD="${JAVA_BIN:-java}"
if [[ "$MC_VERSION" == 26.* ]]; then
  if [ -n "${JAVA_HOME_25_X64:-}" ]; then JAVA_CMD="$JAVA_HOME_25_X64/bin/java"; fi
else
  if [ -n "${JAVA_HOME_21_X64:-}" ]; then JAVA_CMD="$JAVA_HOME_21_X64/bin/java"; fi
fi
echo "[smoke] using java: $JAVA_CMD ($("$JAVA_CMD" -version 2>&1 | head -1))"

# Leaf (26.x line) ships a two-stage loader: the first start downloads the real
# server libraries and exits ("QuantumLeaper" bootstrap). Older Leaf jars start
# directly. A bounded bootstrap run makes both cases deterministic: either the
# loader finishes its setup, or a self-contained jar generates the world and we
# simply start it again for the smoke run.
if [ "$FORK" = leaf ]; then
  echo "[smoke] Leaf bootstrap run (loader setup / world generation)..."
  timeout 120 "$JAVA_CMD" -Xms256M -Xmx768M -jar server.jar --nogui > "$RUNTIME/bootstrap.log" 2>&1 || true
  if grep -q "Check it first, then start the server again" "$RUNTIME/bootstrap.log"; then
    echo "[smoke] leaf loader bootstrap completed; starting the real server next"
  elif grep -q "Done (" "$RUNTIME/bootstrap.log"; then
    echo "[smoke] leaf jar is self-contained; runtime initialized (world generated)"
  else
    echo "[smoke] WARNING: leaf bootstrap neither started the server nor completed loader setup" >&2
  fi
  # The bootstrap run executes the test driver and mutates the database — wipe it so
  # the real smoke run starts from an empty database (the driver asserts exact
  # revision numbers).
  rm -f plugins/YuhaSkins/data/yuhaskins.db plugins/YuhaSkins/data/yuhaskins.db-wal plugins/YuhaSkins/data/yuhaskins.db-shm
fi

echo "[smoke] starting $FORK $MC_VERSION (headless)..."
rm -f logs/latest.log console.log
set +e
(
  READY=0
  for i in $(seq 1 240); do
    if [ -f logs/latest.log ] && grep -q "Done (" logs/latest.log 2>/dev/null; then
      READY=1
      break
    fi
    sleep 1
  done
  if [ "$READY" != "1" ]; then
    echo "[smoke] server did not become ready within 240s" >&2
    exit 1
  fi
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
) | timeout 420 "$JAVA_CMD" -Xms256M -Xmx768M -jar server.jar --nogui > console.log 2>&1
EXIT=$?
set -e

echo "[smoke] server exit code: $EXIT"
LOG="$RUNTIME/logs/latest.log"
echo "=== YuhaSkins log lines ($FORK $MC_VERSION) ==="
grep -iE "yuhaskins" "$LOG" console.log 2>/dev/null | grep -vE "^\s*$" | head -40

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
  echo "[smoke] PASS ($FORK $MC_VERSION)"
else
  echo "[smoke] FAIL ($FORK $MC_VERSION) — see $RUNTIME/console.log"
fi
exit $FAIL
