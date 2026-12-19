# CI/CD Plan — YuhaSkins (GitHub Actions, GitHub-hosted runners)

All workflows live in `.github/workflows/`. Runner: `ubuntu-latest` (GitHub-hosted).
Java toolchains via `actions/setup-java`; Gradle via the committed wrapper
(`./gradlew`), cache via `gradle/actions/setup-gradle@v4`.

## 1. `ci.yml`

Triggers: `push` to `master`/`velo`/`[0-9]+.[0-9]+.[0-9]+`, `pull_request` to
`master`/`velo`, plus a path filter so that PRs touching only `platform/paper/**`
do not need the Velocity jobs to pass and vice versa — but any change under
`common/`, `api/`, `storage/`, `build-logic/`, `settings.gradle.kts`,
`gradle/libs.versions.toml` runs **both** platform jobs (shared code must pass
both consumers).

Jobs:

| Job | Matrix | Steps |
|---|---|---|
| `paper` | Java 21, Java 25 | checkout → setup-java 21 (for toolchains) + foojay → gradle build (`:common:test :api:test :storage:test :platform:paper:build`) → spotless check → `dependencyInsight` diff guard? (no) → upload `platform/paper/build/libs/*.jar` artifact |
| `velocity` | Java 21, Java 25 | same for `:platform:velocity:build` and shared tests |
| `integration` (Docker) | Java 21 | Testcontainers MySQL 8 + PostgreSQL 16 + SQLite: `:storage:test --tests "*Integration*"`; skipped with a visible "skipped (no Docker)" marker if Docker unavailable |
| `compat-compile` | — | compile-only source set against `paper-api 26.4.1` and `velocity-api 4.4.1` latest, run on JDK 25; catches API drift early (see compatibility-matrix) |
| `artifacts` | Java 21 | assemble, verify jar contents (no cross-platform classes, correct `plugin.yml`, correct version), compute SHA-256, upload |

Caching: Gradle wrapper + dependency cache (keyed on `gradle/libs.versions.toml`
and wrapper properties). Build scans not enabled (no org account). Concurrency
group cancels superseded runs on the same ref.

## 2. `compatibility.yml`

Triggers: `workflow_dispatch` (inputs: version list, include-folia, include-bedrock),
nightly `schedule` (`cron: '17 3 * * *'`), and after `master`/`velo` merge to a
version branch. One job per target with `fail-fast: false`:

- Paper: 1.21.1, 1.21.6, 1.21.11, 26.1.2, 26.4.1 — downloads jar via Fill API v3
  with checksum verification, starts headless with `test-driver` plugin, runs
  `scripts/smoke/run-paper.sh` assertions, uploads logs as artifacts on failure.
- Folia: 1.21.11, 26.3 — same harness (`scripts/smoke/run-folia.sh`).
- Velocity: 4.4.1 — proxy harness with two backend Paper instances + shared MySQL
  (`scripts/smoke/run-network.sh`), asserts join-sync across backends.
- Bedrock (optional, `workflow_dispatch`): network harness + Geyser/Floodgate
  containers; marked `continue-on-error: false` only when explicitly requested,
  otherwise advisory.

Results are published to the job summary; each job distinguishes
"automated assertion passed" from "environment could not be provisioned".

## 3. `dependency-review.yml`

Trigger: `pull_request`. Uses `actions/dependency-review-action@v4` with
`license-check` enabled (GPL-3.0-compatible and permissive only, deny
`GPL-3.0-incompatible` and `AGPL` for linked code paths), deny known-vulnerable
advisory entries, and fail on direct dependency additions outside
`gradle/libs.versions.toml`.

## 4. `release.yml`

Trigger: `push` of tag `v*.*.*` **and** `workflow_dispatch` with `version` +
`platforms` inputs (used by `prepare-release`). Runs only on version branches that
match `^\d+\.\d+\.\d+$`.

Steps (in order, with hard gates):

1. Verify `version` == `gradle.properties` `version` == `plugin.yml` ==
   `velocity-plugin.json` == `CHANGELOG.md` top heading == tag name (minus `v`).
2. Full CI equivalent: shared tests + platform tests (both platforms when
   `velo` was merged into the version branch).
3. Build release artifacts: `YuhaSkins-Paper-<ver>.jar`, `YuhaSkins-Velocity-<ver>.jar`.
4. Artifact verification: jar-content rules (no cross-platform classes), descriptor
   check, smoke tests on Paper 1.21.11 + 26.4.1 (+ Velocity when included).
5. Generate `SHA256SUMS` and a `release-verification-summary` (versions tested,
   commit sha, test counts, environment notes).
6. Create the annotated tag `v<ver>` if it does not exist; **fail if the tag
   already exists** (never overwrite).
7. Publish `gh release create` with generated notes + curated changelog section,
   attaching jars + checksums + summary.
8. Push the version branch (`prepare-release` creates it beforehand from the
   release-ready commit and it is re-verified here).

Release notes template includes: platform availability, compatibility table,
installation requirements, known limitations, verification summary.

## 5. `prepare-release.yml` (manual dispatch)

Inputs: `version`, `source-branch` (default `master`), `merge-velo` (boolean).
Creates `git switch -c <version>` from `source-branch`, merges `velo` when
requested (single `--no-ff` merge, resolving root build files to include both
platform modules), pushes the version branch, then pushes the `v<version>` tag
**only** after the branch push succeeds — release is then published by `release.yml`
from the tag. If any step fails, nothing is pushed (all pushes happen last, after
local verification).

## 6. Badges (README)

```
[![CI — Paper](https://github.com/yuhatine/skins/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/yuhatine/skins/actions/workflows/ci.yml)
[![CI — Velocity](https://github.com/yuhatine/skins/actions/workflows/ci.yml/badge.svg?branch=velo)](https://github.com/yuhatine/skins/actions/workflows/ci.yml)
[![Compatibility](https://github.com/yuhatine/skins/actions/workflows/compatibility.yml/badge.svg)](https://github.com/yuhatine/skins/actions/workflows/compatibility.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](https://github.com/yuhatine/skins/blob/master/LICENSE)
[![Release](https://img.shields.io/github/v/release/yuhatine/skins)](https://github.com/yuhatine/skins/releases)
```

Badges are added only after the corresponding workflows exist and have run; no
placeholder badges.

## 7. Conventions

- Third-party actions pinned to a full commit SHA with a version comment (supply
  chain). Official `actions/*` may use `@v5` with a comment, but SHA pinning is
  preferred where the action publishes tags reliably.
- `permissions:` block on every workflow, minimal (`contents: read` for CI;
  `contents: write` for release).
- No self-hosted runners, no external services, no secrets beyond GitHub-provided
  values.
