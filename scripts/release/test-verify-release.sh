#!/usr/bin/env bash
# Local regression tests for scripts/release/verify-release.sh.
#
# Builds temporary git repositories covering every release-integrity case and
# asserts the expected PASS/FAIL. No production release, branch or tag is touched.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SCRIPT="$ROOT/scripts/release/verify-release.sh"
WORK="$(mktemp -d)"
PASS=0
FAIL=0

cleanup() { rm -rf "$WORK"; }
trap cleanup EXIT

setup_repo() { # <dir> <version> [tag-target: head|older|none]
  local dir="$1" version="$2" tag="${3:-head}"
  mkdir -p "$dir/platform/paper/src/main/resources" "$dir/platform/velocity/src/main/resources"
  (
    cd "$dir"
    git init -q -b master
    git config user.email test@example.com
    git config user.name test
    echo "version=$version" > gradle.properties
    mkdir -p docs
    printf '# Changelog\n\n## [%s] - 2026-12-20\n### Added\n- x\n' "$version" > CHANGELOG.md
    cat > platform/paper/src/main/resources/plugin.yml <<EOF
name: YuhaSkins
version: \${version}
main: cv.yuhatine.skins.paper.YuhaSkinsPlugin
EOF
    cat > platform/velocity/src/main/resources/velocity-plugin.json <<EOF
{"id":"yuhaskins","name":"YuhaSkins","version":"\${version}"}
EOF
    git add -A
    git commit -q -m "initial $version"
    git switch -c "$version"
    git commit -q --allow-empty -m "release prep $version"
  ) >/dev/null 2>&1
  case "$tag" in
    head)   (cd "$dir" && git tag -a "v$version" -m "release" 2>/dev/null) ;;
    older)  (cd "$dir" && git tag -a "v$version" -m "stale" HEAD~1 2>/dev/null) ;;
    none)   : ;;
  esac
  (cd "$dir" && git update-ref "refs/remotes/origin/$version" "refs/heads/$version") >/dev/null 2>&1
}

run_verify() { # <dir> <version> [extra args...]
  local dir="$1" version="$2"; shift 2
  REPO_DIR="$dir" bash "$SCRIPT" "$version" "$@" >/dev/null 2>&1
}

expect_pass() {
  if run_verify "$@"; then
    echo "PASS(✓) $1"
    PASS=$((PASS + 1))
  else
    echo "FAIL: expected success for $1 $2"
    REPO_DIR="$1" bash "$SCRIPT" "$2" "${@:3}" >&2
    FAIL=$((FAIL + 1))
  fi
}

expect_fail() {
  local reason="$1"; shift
  local dir="$1" version="$2"; shift 2
  if run_verify "$dir" "$version" "$@"; then
    echo "FAIL: expected failure ($reason)"
    FAIL=$((FAIL + 1))
  else
    echo "PASS(✗) $reason"
    PASS=$((PASS + 1))
  fi
}

# --- scenarios -------------------------------------------------------------

setup_repo "$WORK/ok-tag" "1.0.1" head
expect_pass "$WORK/ok-tag" "1.0.1"

setup_repo "$WORK/ok-no-tag" "1.0.1" none
expect_pass "$WORK/ok-no-tag" "1.0.1"

setup_repo "$WORK/stale-tag" "1.0.1" older
expect_fail "existing tag points at a different commit" "$WORK/stale-tag" "1.0.1"

setup_repo "$WORK/wrong-branch" "1.0.1" head
(cd "$WORK/wrong-branch" && git update-ref "refs/remotes/origin/1.0.1" HEAD~1) >/dev/null 2>&1
expect_fail "HEAD is not the version branch tip" "$WORK/wrong-branch" "1.0.1"

setup_repo "$WORK/no-branch" "1.0.1" head
(cd "$WORK/no-branch" && git update-ref -d "refs/remotes/origin/1.0.1") >/dev/null 2>&1
expect_fail "version branch missing" "$WORK/no-branch" "1.0.1"

setup_repo "$WORK/bad-metadata" "1.0.1" head
echo "version=9.9.9" > "$WORK/bad-metadata/gradle.properties"
(cd "$WORK/bad-metadata" && git add -A && git commit -q -m drift && git update-ref "refs/remotes/origin/1.0.1" refs/heads/1.0.1) >/dev/null 2>&1
expect_fail "gradle.properties disagrees with the release version" "$WORK/bad-metadata" "1.0.1"

expect_fail "invalid version syntax" "$WORK/ok-tag" "1.0.10"
expect_fail "invalid version syntax (non-numeric)" "$WORK/ok-tag" "one.point.zero"

setup_repo "$WORK/ok-artifacts" "1.0.1" head
mkdir -p "$WORK/ok-artifacts/dist"
echo "paper-bytes" > "$WORK/ok-artifacts/dist/YuhaSkins-Paper-1.0.1.jar"
echo "velocity-bytes" > "$WORK/ok-artifacts/dist/YuhaSkins-Velocity-1.0.1.jar"
(
  cd "$WORK/ok-artifacts/dist"
  sha256sum YuhaSkins-Paper-1.0.1.jar YuhaSkins-Velocity-1.0.1.jar > SHA256SUMS
  # minimal descriptors so the artifact inspection passes
  mkdir -p paper velocity
  printf 'name: YuhaSkins\nversion: 1.0.1\n' > paper/plugin.yml
  ( cd paper && zip -q ../YuhaSkins-Paper-1.0.1.jar plugin.yml ) 2>/dev/null || \
    (cd paper && jar cf ../YuhaSkins-Paper-1.0.1.jar plugin.yml 2>/dev/null) || true
  printf '{"id":"yuhaskins","version":"1.0.1"}' > velocity/velocity-plugin.json
  ( cd velocity && zip -q ../YuhaSkins-Velocity-1.0.1.jar velocity-plugin.json ) 2>/dev/null || \
    (cd velocity && jar cf ../YuhaSkins-Velocity-1.0.1.jar velocity-plugin.json 2>/dev/null) || true
  sha256sum YuhaSkins-Paper-1.0.1.jar YuhaSkins-Velocity-1.0.1.jar > SHA256SUMS
) >/dev/null 2>&1
expect_pass "$WORK/ok-artifacts" "1.0.1" --artifacts dist

mkdir -p "$WORK/missing-velocity/dist"
cp "$WORK/ok-artifacts/dist/YuhaSkins-Paper-1.0.1.jar" "$WORK/missing-velocity/dist/" 2>/dev/null
cp "$WORK/ok-artifacts/dist/SHA256SUMS" "$WORK/missing-velocity/dist/" 2>/dev/null
expect_fail "missing Velocity artifact" "$WORK/missing-velocity" "1.0.1" --artifacts dist

mkdir -p "$WORK/bad-checksum/dist"
cp "$WORK/ok-artifacts/dist/"*.jar "$WORK/bad-checksum/dist/" 2>/dev/null
printf 'deadbeef  YuhaSkins-Paper-1.0.1.jar\n' > "$WORK/bad-checksum/dist/SHA256SUMS"
expect_fail "checksum mismatch" "$WORK/bad-checksum" "1.0.1" --artifacts dist

# dispatch from a non-version ref must not be possible to satisfy: the script
# requires HEAD == origin/<version>, which a random branch checkout violates.
setup_repo "$WORK/dispatch-other-ref" "1.0.1" head
(cd "$WORK/dispatch-other-ref" && git switch -q master && git commit -q --allow-empty -m other) >/dev/null 2>&1
expect_fail "manual dispatch from a non-version ref" "$WORK/dispatch-other-ref" "1.0.1"

echo
echo "verify-release tests: $PASS passed, $FAIL failed"
if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
