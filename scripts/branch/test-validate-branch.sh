#!/usr/bin/env bash
# Local regression tests for scripts/branch/validate-branch.sh.
#
# Fixture: a repository with gradle.properties version=1.1.0 and both platform
# module markers, so version-branch metadata checks can be exercised.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SCRIPT="$ROOT/scripts/branch/validate-branch.sh"
WORK="$(mktemp -d)"
PASS=0
FAIL=0
LAST_ERROR=""

cleanup() { rm -rf "$WORK"; }
trap cleanup EXIT

mkdir -p "$WORK/repo/platform/paper/src" "$WORK/repo/platform/velocity/src"
(
  cd "$WORK/repo"
  git init -q -b master
  git config user.email t@e.c
  git config user.name t
  echo "version=1.1.0" > gradle.properties
  printf 'name: YuhaSkins\nversion: ${version}\n' > platform/paper/build.gradle.kts
  printf 'plugins {}\n' > platform/velocity/build.gradle.kts
  git add -A && git commit -qm "fixture"
) >/dev/null 2>&1

run() { # <branch> <event> [base]
  LAST_ERROR="$(REPO_DIR="$WORK/repo" bash "$SCRIPT" "$1" "$2" "${3:-}" 2>&1 >/dev/null || true)"
  REPO_DIR="$WORK/repo" bash "$SCRIPT" "$1" "$2" "${3:-}" >/dev/null 2>&1
}

expect_pass() { # <branch> <event> [base]
  if run "$@"; then
    echo "PASS(✓) $1/$2 ${3:+→ $3}"
    PASS=$((PASS + 1))
  else
    echo "FAIL: expected success for '$1' '$2' ${3:+→ $3}"
    echo "      validator said: $LAST_ERROR"
    FAIL=$((FAIL + 1))
  fi
}

expect_fail() { # <branch> <event> [base]
  if run "$@"; then
    echo "FAIL: expected failure for '$1' '$2' ${3:+→ $3} — validator said: $LAST_ERROR"
    FAIL=$((FAIL + 1))
  else
    echo "PASS(✗) reject '$1' '$2' ${3:+→ $3}"
    PASS=$((PASS + 1))
  fi
}

# --- naming: allowed -----------------------------------------------------------
expect_pass master push
expect_pass dev push
expect_pass velo push
expect_pass paper-1.1.0 push
expect_pass velo-1.1.0 push
expect_pass feature/skin-cache push
expect_pass fix/dns-timeout push
expect_pass hotfix/paper-1.0.1 push

# --- naming: rejected ------------------------------------------------------------
expect_fail "feature/SkinCache" push          # uppercase topic
expect_fail "my-experiment" push              # unstructured name
expect_fail "velocity-1.1.0" push             # wrong prefix (must be velo-)
expect_fail "paper-1.1" push                  # incomplete version
expect_fail "hotfix/1.0.1" push               # hotfix without platform
expect_fail "hotfix/velocity2-1.0.1" push     # hotfix with unknown platform

# --- version-branch metadata (push) ----------------------------------------------
expect_pass paper-1.1.0 push                  # matches gradle.properties 1.1.0
expect_fail paper-2.0.0 push                  # metadata mismatch

# --- merge-target rules (pull_request) --------------------------------------------
expect_pass dev pull_request master
expect_pass velo pull_request master
expect_pass feature/x pull_request master
expect_pass fix/x pull_request master
expect_pass hotfix/paper-1.0.1 pull_request master
expect_fail "unstructured" pull_request master
expect_fail paper-1.1.0 pull_request master   # release branches take no PRs

expect_pass feature/x pull_request dev
expect_pass fix/x pull_request dev
expect_pass velo pull_request dev
expect_pass master pull_request dev
expect_fail "unstructured" pull_request dev
expect_fail paper-1.1.0 pull_request dev

expect_pass master pull_request velo          # synchronization
expect_pass dev pull_request velo             # integration backflow
expect_fail feature/x pull_request velo

expect_fail feature/x pull_request paper-1.1.0
expect_fail feature/x pull_request somewhere  # unknown base

echo
echo "branch validation tests: $PASS passed, $FAIL failed"
if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
