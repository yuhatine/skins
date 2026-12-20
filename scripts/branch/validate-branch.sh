#!/usr/bin/env bash
# validate-branch.sh <branch-name> <event> [<base-branch>]
#
# Validates YuhaSkins branch naming conventions and (on push) the version metadata
# of platform version branches. Run from the repository root (or set REPO_DIR).
#
#   event: push | pull_request
#   base:  for pull_request events, the target branch
#
# Allowed branch names:
#   master, dev, velo
#   paper-X.Y.Z, velo-X.Y.Z            (stable release branches)
#   feature/<topic>, fix/<topic>       (topic: lowercase letters, digits, dashes)
#   hotfix/<platform>-X.Y.Z            (platform: paper | velo)
#
# Merge-target rules (pull_request):
#   master  ← dev, velo, feature/*, fix/*, hotfix/*
#   dev     ← feature/*, fix/*, velo, master
#   velo    ← master, dev (sync)
#   paper-X.Y.Z / velo-X.Y.Z are release branches: no PRs (changes arrive via
#   controlled merges or the prepare-release workflow).
set -euo pipefail

BRANCH="${1:-}"
EVENT="${2:-}"
BASE="${3:-}"
REPO_DIR="${REPO_DIR:-$(pwd)}"

fail() {
  echo "BRANCH-VALIDATE: FAIL — $1" >&2
  exit 1
}

[ -n "$BRANCH" ] || fail "no branch name given"
[ -n "$EVENT" ] || fail "no event given (push | pull_request)"

cd "$REPO_DIR"

VERSION_BRANCH_PATTERN='^(paper|velo)-([0-9]+)\.([0-9]+)\.([0-9]+)$'
TOPIC_PATTERN='^(feature|fix)/[a-z0-9][a-z0-9-]*$'
HOTFIX_PATTERN='^hotfix/(paper|velo)-[0-9]+\.[0-9]+\.[0-9]+$'

BRANCH_KIND=""
if [ "$BRANCH" = "master" ] || [ "$BRANCH" = "dev" ] || [ "$BRANCH" = "velo" ]; then
  BRANCH_KIND="permanent"
elif echo "$BRANCH" | grep -qE "$VERSION_BRANCH_PATTERN"; then
  BRANCH_KIND="version"
elif echo "$BRANCH" | grep -qE "$TOPIC_PATTERN"; then
  BRANCH_KIND="topic"
elif echo "$BRANCH" | grep -qE "$HOTFIX_PATTERN"; then
  BRANCH_KIND="hotfix"
else
  fail "branch name '$BRANCH' does not follow the YuhaSkins convention (master, dev, velo, paper-X.Y.Z, velo-X.Y.Z, feature/<topic>, fix/<topic>, hotfix/<platform>-X.Y.Z)"
fi

# Version-branch metadata: the branch version must match gradle.properties and the
# platform directory must exist (push events only; PR refs have no reliable tree).
if [ "$EVENT" = push ] && [ "$BRANCH_KIND" = version ]; then
  BRANCH_VERSION="$(echo "$BRANCH" | sed -E 's/^(paper|velo)-//')"
  PROP_VERSION="$(grep -E '^version=' gradle.properties 2>/dev/null | cut -d= -f2 | tr -d '[:space:]' || true)"
  [ "$PROP_VERSION" = "$BRANCH_VERSION" ] \
    || fail "version branch '$BRANCH' requires gradle.properties version=$BRANCH_VERSION (found '${PROP_VERSION:-nothing}')"
  PLATFORM="$(echo "$BRANCH" | cut -d- -f1)"
  if [ "$PLATFORM" = paper ]; then
    [ -f platform/paper/build.gradle.kts ] || fail "a paper-X.Y.Z branch must contain platform/paper"
  else
    [ -f platform/velocity/build.gradle.kts ] || fail "a velo-X.Y.Z branch must contain platform/velocity"
  fi
fi

# Merge-target rules for pull requests.
if [ "$EVENT" = pull_request ]; then
  [ -n "$BASE" ] || fail "pull_request validation requires the base branch"
  case "$BASE" in
    master)
      case "$BRANCH" in
        dev|velo) : ;;
        feature/*|fix/*) : ;;
        hotfix/*) : ;;
        *) fail "PRs to master must come from dev, velo, feature/*, fix/* or hotfix/* (got '$BRANCH')" ;;
      esac
      ;;
    dev)
      case "$BRANCH" in
        feature/*|fix/*|velo|master) : ;;
        *) fail "PRs to dev must come from feature/*, fix/*, velo or master (got '$BRANCH')" ;;
      esac
      ;;
    velo)
      case "$BRANCH" in
        master|dev) : ;;
        *) fail "PRs to velo are for synchronization only (from master or dev; got '$BRANCH')" ;;
      esac
      ;;
    paper-*|velo-*)
      fail "release branches ($BASE) receive changes only via controlled merges or the prepare-release workflow — do not open PRs against them"
      ;;
    *)
      fail "unknown PR base branch '$BASE'"
      ;;
  esac
fi

echo "BRANCH-VALIDATE: PASS ($BRANCH, $EVENT${BASE:+, base: $BASE}, kind: $BRANCH_KIND)"
