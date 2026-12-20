#!/usr/bin/env bash
# verify-release.sh <platform> <version> [--artifacts <dir>] [--branch <name>]
#
# Validates the release invariant for a platform-specific release:
#   version branch (or dev for prereleases) == HEAD == tag target,
#   metadata consistency, and (with --artifacts) that the platform artifact exists
#   and matches its published checksum.
#
#   platform: "paper" | "velocity" | "legacy"
#   version:  X.Y.Z (stable) or X.Y.Z-alpha.N | X.Y.Z-beta.N | X.Y.Z-rc.N (prerelease)
#
# Tag naming:  paper-v<version> | velo-v<version>   (legacy: v<version>)
# Branch:      paper-<version> | velo-<version>     (legacy: <version>)
#              prereleases are validated against the "dev" branch by default.
#
# Exits non-zero with an explicit reason on any violation.
set -euo pipefail

fail() {
  echo "RELEASE-VERIFY: FAIL — $1" >&2
  exit 1
}

PLATFORM="${1:-}"
VERSION="${2:-}"
ARTIFACTS_DIR=""
BRANCH_OVERRIDE=""
MODE="stable" # or prerelease
ARGS=("${@:3}")
while [ ${#ARGS[@]} -gt 0 ]; do
  case "${ARGS[0]}" in
    --artifacts) ARTIFACTS_DIR="${ARGS[1]}"; ARGS=("${ARGS[@]:2}") ;;
    --branch) BRANCH_OVERRIDE="${ARGS[1]}"; ARGS=("${ARGS[@]:2}") ;;
    *) fail "unknown argument: ${ARGS[0]}" ;;
  esac
done

REPO_DIR="${REPO_DIR:-$(pwd)}"

cd "$REPO_DIR"

# 1. Platform.
BRANCH_PREFIX=""
case "$PLATFORM" in
  paper) ARTIFACT_PREFIX="YuhaSkins-Paper"; BRANCH_PREFIX="paper" ;;
  velocity) ARTIFACT_PREFIX="YuhaSkins-Velocity"; BRANCH_PREFIX="velo" ;;
  legacy) ARTIFACT_PREFIX="YuhaSkins" ;; # handled below with the legacy naming
  "" ) fail "no platform argument (paper | velocity | legacy)" ;;
  *) fail "unknown platform '$PLATFORM' (expected paper, velocity or legacy)" ;;
esac

# 2. Version syntax: semantic with optional prerelease suffix (alpha/beta/rc).
BASE_VERSION="$VERSION"
PRERELEASE_SUFFIX=""
if echo "$VERSION" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+-(alpha|beta|rc)\.[0-9]+$'; then
  MODE="prerelease"
  BASE_VERSION="${VERSION%%-*}"
  PRERELEASE_SUFFIX="${VERSION#*-}"
elif ! echo "$VERSION" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  fail "version '$VERSION' is not semantic (expected major.minor.patch[-alpha.N|-beta.N|-rc.N])"
fi
if [ "$MODE" = stable ]; then
  PATCH="$(echo "$BASE_VERSION" | cut -d. -f3)"
  [ "$PATCH" -lt 10 ] || fail "patch version '$PATCH' must stay below 10 (use a minor bump instead)"
fi

# 3. Branch and tag naming per platform (with legacy compatibility).
BRANCH="$BRANCH_OVERRIDE"
TAG=""
if [ "$PLATFORM" = legacy ]; then
  # Historical convention: tag v<version>, branch <version> (e.g. the published 1.0.0).
  [ "$MODE" = stable ] || fail "legacy releases do not support prerelease versions"
  TAG="v$VERSION"
  BRANCH="${BRANCH_OVERRIDE:-$VERSION}"
else
  TAG="${BRANCH_PREFIX}-v$VERSION"
  if [ -n "$BRANCH_OVERRIDE" ]; then
    BRANCH="$BRANCH_OVERRIDE"
  elif [ "$MODE" = prerelease ]; then
    BRANCH="dev" # prereleases are always cut from the integration branch
  else
    BRANCH="${BRANCH_PREFIX}-${VERSION}"
  fi
fi

# 4. The release branch must exist on origin and HEAD must be its tip
#    (prereleases are validated against dev).
if ! git rev-parse -q --verify "refs/remotes/origin/$BRANCH" >/dev/null 2>&1; then
  fail "release branch 'origin/$BRANCH' does not exist — releases are built from a version branch (or 'dev' for prereleases)"
fi
HEAD_SHA="$(git rev-parse HEAD)"
BRANCH_SHA="$(git rev-parse "refs/remotes/origin/$BRANCH")"
[ "$HEAD_SHA" = "$BRANCH_SHA" ] || fail "HEAD ($HEAD_SHA) is not the tip of origin/$BRANCH ($BRANCH_SHA) — refusing to build from a different commit"

# 5. Metadata consistency.
#    Stable: gradle.properties must already carry the release version.
#    Prerelease: gradle.properties carries the base version and CI overrides the
#    project version with -Pversion=<full version>.
PROP_VERSION="$(grep -E '^version=' gradle.properties | cut -d= -f2 | tr -d '[:space:]')"
if [ "$MODE" = stable ]; then
  [ "$PROP_VERSION" = "$VERSION" ] || fail "gradle.properties version ($PROP_VERSION) does not match the release version ($VERSION)"
  grep -q "## \\[$BASE_VERSION\\]" CHANGELOG.md || fail "CHANGELOG.md has no section for $BASE_VERSION"
else
  [ "$PROP_VERSION" = "$BASE_VERSION" ] || fail "gradle.properties version ($PROP_VERSION) does not match the prerelease base version ($BASE_VERSION)"
fi
grep -qF 'version: ${version}' platform/paper/src/main/resources/plugin.yml \
  || fail "plugin.yml does not interpolate \${version} (metadata could drift from gradle.properties)"
if [ -f platform/velocity/src/main/resources/velocity-plugin.json ]; then
  tr -d '[:space:]' < platform/velocity/src/main/resources/velocity-plugin.json \
    | grep -qF '"version":"${version}"' \
    || fail "velocity-plugin.json does not interpolate \${version}"
fi

# 6. Tag relationship: absent (created after validation) or pointing at HEAD.
#    A version number is only ever released once: any colliding tag is refused.
for candidate in "v$BASE_VERSION" "paper-v$VERSION" "velo-v$VERSION"; do
  if [ "$candidate" = "$TAG" ]; then continue; fi
  if git rev-parse -q --verify "refs/tags/$candidate" >/dev/null 2>&1; then
    fail "tag '$candidate' already exists — version $BASE_VERSION was already released"
  fi
done
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null 2>&1; then
  TAG_SHA="$(git rev-parse -q --verify "refs/tags/$TAG^{commit}")"
  [ "$TAG_SHA" = "$HEAD_SHA" ] || fail "tag $TAG points at $TAG_SHA but the verified release commit is $HEAD_SHA — never move an existing tag"
  echo "RELEASE-VERIFY: tag $TAG points at the verified commit $HEAD_SHA"
else
  echo "RELEASE-VERIFY: tag $TAG does not exist yet (created only after all checks pass)"
fi

# 7. Artifacts: built from the verified commit, checksums verified. A release ships
#    exactly the artifact of its platform.
if [ -n "$ARTIFACTS_DIR" ]; then
  if [ "$PLATFORM" = legacy ]; then
    fail "legacy releases do not produce new artifacts"
  fi
  PLATFORM_JAR="$ARTIFACTS_DIR/$ARTIFACT_PREFIX-$VERSION.jar"
  [ -f "$PLATFORM_JAR" ] || fail "missing required artifact $PLATFORM_JAR"
  [ -f "$ARTIFACTS_DIR/SHA256SUMS" ] || fail "missing $ARTIFACTS_DIR/SHA256SUMS"
  grep -qF "$(basename "$PLATFORM_JAR")" "$ARTIFACTS_DIR/SHA256SUMS" || fail "SHA256SUMS does not cover $(basename "$PLATFORM_JAR")"
  (cd "$ARTIFACTS_DIR" && sha256sum -c SHA256SUMS >/dev/null) || fail "artifact checksums do not match SHA256SUMS"
  command -v unzip >/dev/null || fail "unzip is required for artifact inspection"
  if [ "$PLATFORM" = paper ]; then
    unzip -p "$PLATFORM_JAR" plugin.yml | grep -qF "version: $VERSION" || fail "Paper jar plugin.yml version does not match $VERSION"
  else
    unzip -p "$PLATFORM_JAR" velocity-plugin.json | tr -d '[:space:]' \
      | grep -qF "\"version\":\"$VERSION\"" || fail "Velocity jar descriptor version does not match $VERSION"
  fi
  echo "RELEASE-VERIFY: artifacts verified for $PLATFORM $VERSION (commit $HEAD_SHA)"
fi

echo "RELEASE-VERIFY: PASS ($PLATFORM $VERSION, $MODE, commit $HEAD_SHA, branch $BRANCH)"
