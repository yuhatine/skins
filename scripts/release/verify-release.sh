#!/usr/bin/env bash
# verify-release.sh <version> [--artifacts <dist-dir>]
#
# Validates the release invariant: version branch == HEAD == tag target, metadata
# consistency, and (with --artifacts) that the built artifacts exist and match their
# published checksums. Exits non-zero with an explicit reason on any violation.
#
# Environment:
#   REPO_DIR       repository under test (default: current directory)
set -euo pipefail

VERSION="${1:-}"
ARTIFACTS_DIR=""
if [ "${2:-}" = "--artifacts" ]; then
  ARTIFACTS_DIR="${3:-dist}"
fi
REPO_DIR="${REPO_DIR:-$(pwd)}"

fail() {
  echo "RELEASE-VERIFY: FAIL — $1" >&2
  exit 1
}

cd "$REPO_DIR"

# 1. Version syntax: semver, patch component below 10.
[ -n "$VERSION" ] || fail "no version argument"
echo "$VERSION" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$' || fail "version '$VERSION' is not semantic (expected major.minor.patch)"
PATCH="$(echo "$VERSION" | cut -d. -f3)"
[ "$PATCH" -lt 10 ] || fail "patch version '$PATCH' must stay below 10 (use a minor bump instead)"

# 2. The version branch must exist on origin.
if ! git rev-parse -q --verify "refs/remotes/origin/$VERSION" >/dev/null 2>&1; then
  fail "version branch 'origin/$VERSION' does not exist — releases are built from a version branch"
fi

# 3. The checked-out commit must be the tip of the version branch.
HEAD_SHA="$(git rev-parse HEAD)"
BRANCH_SHA="$(git rev-parse "refs/remotes/origin/$VERSION")"
[ "$HEAD_SHA" = "$BRANCH_SHA" ] || fail "HEAD ($HEAD_SHA) is not the tip of origin/$VERSION ($BRANCH_SHA) — refusing to build from a different commit"

# 4-6. Metadata consistency.
PROP_VERSION="$(grep -E '^version=' gradle.properties | cut -d= -f2 | tr -d '[:space:]')"
[ "$PROP_VERSION" = "$VERSION" ] || fail "gradle.properties version ($PROP_VERSION) does not match the release version ($VERSION)"
grep -q "## \[$VERSION\]" CHANGELOG.md || fail "CHANGELOG.md has no section for $VERSION"
grep -qF 'version: ${version}' platform/paper/src/main/resources/plugin.yml \
  || fail "plugin.yml does not interpolate \${version} (metadata could drift from gradle.properties)"
if [ -f platform/velocity/src/main/resources/velocity-plugin.json ]; then
  # Accept both pretty-printed and compact JSON.
  tr -d '[:space:]' < platform/velocity/src/main/resources/velocity-plugin.json \
    | grep -qF '"version":"${version}"' \
    || fail "velocity-plugin.json does not interpolate \${version}"
fi

# 7. Tag relationship: absent (created after validation) or pointing at HEAD.
TAG="v$VERSION"
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null 2>&1; then
  TAG_SHA="$(git rev-parse -q --verify "refs/tags/$TAG^{commit}")"
  [ "$TAG_SHA" = "$HEAD_SHA" ] || fail "tag $TAG points at $TAG_SHA but the verified release commit is $HEAD_SHA — never move an existing tag"
  echo "RELEASE-VERIFY: tag $TAG points at the verified commit $HEAD_SHA"
else
  echo "RELEASE-VERIFY: tag $TAG does not exist yet (created only after all checks pass)"
fi

# 8-9. Artifacts: built from the verified commit, checksums verified.
if [ -n "$ARTIFACTS_DIR" ]; then
  PAPER_JAR="$ARTIFACTS_DIR/YuhaSkins-Paper-$VERSION.jar"
  VELOCITY_JAR="$ARTIFACTS_DIR/YuhaSkins-Velocity-$VERSION.jar"
  [ -f "$PAPER_JAR" ] || fail "missing required artifact $PAPER_JAR"
  [ -f "$VELOCITY_JAR" ] || fail "missing required artifact $VELOCITY_JAR (both platforms are mandatory in a release)"
  [ -f "$ARTIFACTS_DIR/SHA256SUMS" ] || fail "missing $ARTIFACTS_DIR/SHA256SUMS"
  (cd "$ARTIFACTS_DIR" && sha256sum -c SHA256SUMS >/dev/null) || fail "artifact checksums do not match SHA256SUMS"
  command -v unzip >/dev/null || fail "unzip is required for artifact inspection"
  unzip -p "$PAPER_JAR" plugin.yml | grep -q "version: $VERSION" || fail "Paper jar plugin.yml version does not match $VERSION"
  # Accept both pretty-printed and compact JSON in the packaged descriptor.
  unzip -p "$VELOCITY_JAR" velocity-plugin.json | tr -d '[:space:]' \
    | grep -qF "\"version\":\"$VERSION\"" || fail "Velocity jar descriptor version does not match $VERSION"
  echo "RELEASE-VERIFY: artifacts verified for $VERSION (commit $HEAD_SHA)"
fi

echo "RELEASE-VERIFY: PASS (version $VERSION, commit $HEAD_SHA)"
