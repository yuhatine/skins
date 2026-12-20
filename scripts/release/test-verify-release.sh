#!/usr/bin/env bash
# Local regression tests for scripts/release/verify-release.sh (platform-aware).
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

# setup_repo <dir> <gradle-version> <branch> <tagname|none> [extra origin refs...]
setup_repo() {
  local dir="$1" version="$2" branch="$3" tagname="${4:-none}"; shift 4
  mkdir -p "$dir/platform/paper/src/main/resources" "$dir/platform/velocity/src/main/resources"
  (
    cd "$dir"
    git init -q -b master
    git config user.email test@example.com
    git config user.name test
    echo "version=$version" > gradle.properties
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
    if [ "$branch" != "dev" ]; then
      git branch -q dev
    fi
    git switch -qc "$branch" 2>/dev/null || git switch -q "$branch"
    git commit -q --allow-empty -m "release prep $branch"
    if [ "$tagname" != "none" ]; then
      git tag -a "$tagname" -m "release"
    fi
    git update-ref "refs/remotes/origin/$branch" "refs/heads/$branch"
  ) >/dev/null 2>&1
  for extra in "$@"; do
    (cd "$dir" && git update-ref "refs/remotes/origin/$extra" "refs/heads/$extra") >/dev/null 2>&1
  done
}

run_verify() { # <dir> then script args...
  local dir="$1"; shift
  REPO_DIR="$dir" bash "$SCRIPT" "$@" >/dev/null 2>&1
}

expect_pass() {
  local label="$1" dir="$2"; shift 2
  if run_verify "$dir" "$@"; then
    echo "PASS(✓) $label"
    PASS=$((PASS + 1))
  else
    echo "FAIL: expected success — $label"
    REPO_DIR="$dir" bash "$SCRIPT" "$@" >&2
    FAIL=$((FAIL + 1))
  fi
}

expect_fail() {
  local label="$1" dir="$2"; shift 2
  if run_verify "$dir" "$@"; then
    echo "FAIL: expected failure — $label"
    FAIL=$((FAIL + 1))
  else
    echo "PASS(✗) $label"
    PASS=$((PASS + 1))
  fi
}

# --- stable paper release ---------------------------------------------------
setup_repo "$WORK/paper-ok" "1.1.1" "paper-1.1.1" "paper-v1.1.1" dev
expect_pass "stable paper: matching branch + matching tag" "$WORK/paper-ok" paper 1.1.1

setup_repo "$WORK/paper-no-tag" "1.1.0" "paper-1.1.0" none dev
expect_pass "stable paper: tag absent (created after checks)" "$WORK/paper-no-tag" paper 1.1.0

setup_repo "$WORK/paper-stale-tag" "1.1.0" "paper-1.1.0" "paper-v1.1.0" dev
(cd "$WORK/paper-stale-tag" && git tag -d paper-v1.1.0 && git tag -a paper-v1.1.0 -m stale HEAD~1) >/dev/null 2>&1
expect_fail "paper tag points at a different commit" "$WORK/paper-stale-tag" paper 1.1.0

# --- stable velocity release --------------------------------------------------
setup_repo "$WORK/velocity-ok" "1.1.0" "velo-1.1.0" none dev
expect_pass "stable velocity: matching branch + no tag" "$WORK/velocity-ok" velocity 1.1.0

# --- prerelease from dev --------------------------------------------------------
# dev is the HEAD the prerelease tag will point at.
setup_repo "$WORK/prerelease" "1.1.0" "dev" none
expect_pass "paper prerelease rc.1 validated against dev" "$WORK/prerelease" paper 1.1.0-rc.1
expect_pass "velocity prerelease rc.1 validated against dev" "$WORK/prerelease" velocity 1.1.0-rc.1
# --branch dev is the implicit default; an explicit wrong branch must fail
expect_fail "paper prerelease validated against a non-tip branch" "$WORK/prerelease" paper 1.1.0-rc.1 --branch paper-1.1.0

# --- legacy compatibility -------------------------------------------------------
setup_repo "$WORK/legacy" "1.0.0" "1.0.0" "v1.0.0"
expect_pass "legacy v1.0.0 + branch 1.0.0" "$WORK/legacy" legacy 1.0.0
expect_fail "legacy does not support prereleases" "$WORK/legacy" legacy 1.0.0-rc.1

# --- duplicate version refusal ----------------------------------------------------
setup_repo "$WORK/duplicate" "1.1.0" "paper-1.1.0" none dev
(cd "$WORK/duplicate" && git tag -a v1.1.0 -m "existing release under the legacy convention") >/dev/null 2>&1
expect_fail "version 1.1.0 already released under a different platform tag" "$WORK/duplicate" paper 1.1.0

# --- branch/commit integrity -------------------------------------------------------
setup_repo "$WORK/wrong-tip" "1.1.0" "paper-1.1.0" none dev
(cd "$WORK/wrong-tip" && git update-ref "refs/remotes/origin/paper-1.1.0" HEAD~1) >/dev/null 2>&1
expect_fail "HEAD is not the version branch tip" "$WORK/wrong-tip" paper 1.1.0

setup_repo "$WORK/missing-branch" "1.1.0" "paper-1.1.0" none dev
(cd "$WORK/missing-branch" && git update-ref -d "refs/remotes/origin/paper-1.1.0") >/dev/null 2>&1
expect_fail "version branch missing" "$WORK/missing-branch" paper 1.1.0

# --- version syntax ------------------------------------------------------------------
setup_repo "$WORK/syntax" "1.1.0" "dev" none
expect_fail "patch version 10 refused" "$WORK/syntax" paper 1.1.10
expect_fail "non-semantic version refused" "$WORK/syntax" paper "one.point.zero"
expect_fail "unknown prerelease kind refused" "$WORK/syntax" paper 1.1.0-beta1
expect_pass "beta prerelease accepted" "$WORK/syntax" paper 1.1.0-beta.2 --branch dev


# --- metadata --------------------------------------------------------------------------
setup_repo "$WORK/bad-metadata" "1.1.0" "paper-1.1.0" none dev
echo "version=9.9.9" > "$WORK/bad-metadata/gradle.properties"
(cd "$WORK/bad-metadata" && git add -A && git commit -q -m drift
  git update-ref "refs/remotes/origin/paper-1.1.0" refs/heads/paper-1.1.0) >/dev/null 2>&1
expect_fail "gradle.properties disagrees with the release version" "$WORK/bad-metadata" paper 1.1.0

# --- artifacts --------------------------------------------------------------------------
setup_repo "$WORK/artifacts" "1.1.0" "paper-1.1.0" none dev
mkdir -p "$WORK/artifacts/dist/paper"
printf 'name: YuhaSkins\nversion: 1.1.0\n' > "$WORK/artifacts/dist/paper/plugin.yml"
rm -f "$WORK/artifacts/dist/YuhaSkins-Paper-1.1.0.jar"
if command -v zip >/dev/null; then
  (cd "$WORK/artifacts/dist/paper" && zip -q ../YuhaSkins-Paper-1.1.0.jar plugin.yml)
else
  (cd "$WORK/artifacts/dist/paper" && jar cf ../YuhaSkins-Paper-1.1.0.jar plugin.yml)
fi
(cd "$WORK/artifacts/dist" && sha256sum YuhaSkins-Paper-1.1.0.jar > SHA256SUMS) >/dev/null 2>&1
expect_pass "paper artifacts verified" "$WORK/artifacts" paper 1.1.0 --artifacts dist

mkdir -p "$WORK/artifacts-missing/dist"
cp "$WORK/artifacts/dist/SHA256SUMS" "$WORK/artifacts-missing/dist/" 2>/dev/null
expect_fail "missing Paper artifact" "$WORK/artifacts-missing" paper 1.1.0 --artifacts dist

mkdir -p "$WORK/artifacts-nosums/dist"
cp "$WORK/artifacts/dist/YuhaSkins-Paper-1.1.0.jar" "$WORK/artifacts-nosums/dist/" 2>/dev/null
expect_fail "missing SHA256SUMS" "$WORK/artifacts-nosums" paper 1.1.0 --artifacts dist

# velocity artifact set
setup_repo "$WORK/velocity-artifacts" "1.1.0" "velo-1.1.0" none dev
mkdir -p "$WORK/velocity-artifacts/dist/velocity"
printf '{"id":"yuhaskins","version":"1.1.0"}' > "$WORK/velocity-artifacts/dist/velocity/velocity-plugin.json"
rm -f "$WORK/velocity-artifacts/dist/YuhaSkins-Velocity-1.1.0.jar"
if command -v zip >/dev/null; then
  (cd "$WORK/velocity-artifacts/dist/velocity" && zip -q ../YuhaSkins-Velocity-1.1.0.jar velocity-plugin.json)
else
  (cd "$WORK/velocity-artifacts/dist/velocity" && jar cf ../YuhaSkins-Velocity-1.1.0.jar velocity-plugin.json)
fi
(cd "$WORK/velocity-artifacts/dist" && sha256sum YuhaSkins-Velocity-1.1.0.jar > SHA256SUMS) >/dev/null 2>&1
expect_pass "velocity artifacts verified" "$WORK/velocity-artifacts" velocity 1.1.0 --artifacts dist

# a Paper release must not accept a Velocity-only artifact set
expect_fail "paper release refuses a velocity-only artifact set" "$WORK/velocity-artifacts" paper 1.1.0 --artifacts dist

# --- dispatch from a non-version ref -----------------------------------------------------
setup_repo "$WORK/dispatch-ref" "1.1.0" "paper-1.1.0" none dev
(cd "$WORK/dispatch-ref" && git switch -q master && git commit -q --allow-empty -m other) >/dev/null 2>&1
expect_fail "manual dispatch from a non-version ref" "$WORK/dispatch-ref" paper 1.1.0

echo
echo "verify-release tests: $PASS passed, $FAIL failed"
if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
