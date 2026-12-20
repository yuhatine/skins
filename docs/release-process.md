# Release Process

The full policy is enforced by CI; this page documents what it does and how to cut a
release. The invariant: **version branch ⟨version⟩ == tag `v⟨version⟩` == built commit
== published artifacts.**

## One-time per release

1. Land the release changes on `master` (Paper/shared) and `velo` (Velocity), with
   green CI on both.
2. Bump `version` in `gradle.properties` and add the `CHANGELOG.md` section
   (`## [x.y.z] - date`). Version sequence: `1.0.9 → 1.1.0` — the patch component
   never reaches 10.
3. Dispatch **Prepare release** (`prepare-release.yml`) with
   `version=x.y.z`, `source-branch=master`, `merge-velo=true` (or `false` for a
   Paper-only release). The workflow:
   - validates the version syntax and the `gradle.properties`/`CHANGELOG.md` entries;
   - refuses an already-existing version branch or a tag `v<version>` pointing at a
     different commit;
   - creates branch `x.y.z`, merges `velo` when requested, builds **both** platform
     artifacts, and pushes the branch only if everything succeeds.

## Publishing

Dispatch **Release** (`release.yml`) with `version=x.y.z` and `branch=x.y.z`
(tag pushes of `v*.*.*` trigger it automatically). The workflow:

1. Validates version syntax and the version-branch/tag/commit relationship
   (`scripts/release/verify-release.sh`).
2. Runs `:platform:paper:verifyReleaseMetadata` (Gradle/descriptor/CHANGELOG
   consistency).
3. `./gradlew clean build` (all tests, including MySQL/PostgreSQL contract suites).
4. Builds `YuhaSkins-Paper-<v>.jar` and `YuhaSkins-Velocity-<v>.jar` — **both are
   mandatory**; a missing artifact fails the release.
5. Generates `SHA256SUMS` and **verifies** it (`sha256sum -c`).
6. Inspects the jars (platform isolation, embedded version).
7. Runs the headless Paper smoke test with the live API driver.
8. Refuses to overwrite an existing release; creates the tag only after every check
   passed (an existing tag must already point at the verified commit — it is never
   moved).
9. Publishes the GitHub Release with the two jars, `SHA256SUMS` and notes containing
   the release commit SHA and changelog section.

Manual dispatch cannot bypass these validations: the checkout ref is forced to the
version branch and every check runs for both trigger types.

## Local validation

`scripts/release/verify-release.sh <version> [--artifacts <dir>]` can be run against
any checkout. `scripts/release/test-verify-release.sh` builds temporary git
repositories covering 12 scenarios (matching tag, missing tag, stale tag, wrong
branch, missing branch, wrong metadata, invalid syntax, missing Velocity artifact,
checksum mismatch, dispatch from a non-version ref, valid artifact sets) — 12/12 pass.

## Rules

- Never move or delete a published tag; a stale tag fails the release instead.
- A released version branch is immutable; fixes ship in the next version.
- Do not publish development-only or unverified jars; if a required platform build or
  test fails, the release fails.
- All third-party GitHub Actions are pinned to immutable commit SHAs; runners are
  GitHub-hosted only.
