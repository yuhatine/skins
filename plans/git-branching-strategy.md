# Git Branching Strategy — YuhaSkins

> **SUPERSEDED (2026-12-20)** by the platform version-branch model in
> [`plans/branching-strategy.md`](branching-strategy.md) and
> [`docs/branching-strategy.md`](../docs/branching-strategy.md). The legacy `1.0.0`
> version branch and tag `v1.0.0` remain immutable historical artifacts. This
> document is retained for history.

Repository: `https://github.com/yuhatine/skins`
Inspected state on 2026-12-19 before any push:

| Check | Result |
|---|---|
| Remote repository existed | No (404) → created empty, public, no branches |
| `master` exists | No (created locally by `git init -b master`) |
| `velo` exists | No |
| Version branches (`1.0.0`, …) exist | No |
| Tags / releases | None |

No destructive or irreversible operation has been performed or is required. All
branches below are created from scratch and no force-push is ever used.

## 1. Branch topology

```text
master ────●────●────●────────────●──────────────●──  (Paper development, authoritative)
            \                        \              \
             \                        \              └─ merge into 1.0.1
              └─(first sync)          └─ merge into 1.0.0
                \                        \
velo ────────────●────●────●──────────────●────●──────  (Velocity development)
                  \                         \
                   └─ shared-sync           └─ 1.0.0 release branch (both platforms)
                                                   │
                                                   └── tag v1.0.0
```

### Long-lived branches

| Branch | Purpose | Contains | Protected |
|---|---|---|---|
| `master` | Paper plugin development (authoritative) | `common/`, `api/`, `storage/`, `integrations/`, `platform/paper/`, shared build logic, docs, plans | Yes: PR + CI required |
| `velo` | Velocity plugin development | Same shared modules tracked from `master`, plus `platform/velocity/` and Velocity-only integration code. No Paper-specific feature commits. | Yes: PR + CI required |

`velo` is created from `master` once the shared foundation (Stage 2) is stable, so
shared history is linear and shared-module fixes can be synced with ordinary
merges. Paper platform code is never developed on `velo`; Velocity platform code is
never developed on `master`. When a shared-module change on `master` is relevant to
Velocity, a maintainer merges the specific commits into `velo` (or opens a
`sync/shared-<topic>` PR). Blind automated merges are not configured.

### Version branches (one per production release, never deleted, never reused)

Git cannot have two branches named `1.0.0`, so — as allowed by the addendum — a
single version branch carries **both** platform implementations and their build
configuration. It is created at release time as a merge of the release-ready
`master` and `velo` trees:

```text
git switch -c 1.0.0 master
git merge --no-ff velo        # union: platform/paper + platform/velocity
# resolve settings.gradle.kts to include both platform modules (shared file)
./gradlew releaseCheck        # CI runs the same on the version branch
git tag -s v1.0.0 -m "YuhaSkins 1.0.0"
```

Properties of a version branch:

- Points at a tested, release-ready commit; the tag `v1.0.0` points at the same commit.
- `1.0.0` contains Paper **and** Velocity release sources. If only Paper is ready
  for a release, the version branch is created from `master` only, the release
  notes state Velocity is not included, and only `YuhaSkins-Paper-<ver>.jar` is
  attached. The next release that adds Velocity copies the missing platform in.
- Build produces separate artifacts: `YuhaSkins-Paper-<ver>.jar` and
  `YuhaSkins-Velocity-<ver>.jar`. No Velocity class ever enters the Paper jar or
  vice versa (enforced by a Gradle verification task and an artifact-content test).
- Historical version branches are never modified after the tag is published and
  never deleted. The newest version branch may share the Paper implementation with
  `master` at release time, but shared fixes made *after* a release flow `master` →
  `velo` only — they are never backported into an already released version branch.

### Tags and GitHub Releases

- Annotated, signed tags `v1.0.0`, `v1.0.1`, … created **only** by the release
  workflow after all required CI jobs pass on the version branch.
- Existing tags/releases are never overwritten; the release workflow fails if the
  tag already exists.
- Release assets: production jars, `SHA256SUMS`, changelog section, compatibility
  table, installation notes, verification summary.

## 2. Version policy

Sequence is strictly: `1.0.0 … 1.0.9 → 1.1.0 … 1.1.9 → 1.2.0 …`. Patch component
is never ≥ 10; after `.9` the minor increments and patch resets to 0. A single
`gradle.properties` property `version` is the source of truth; a Gradle
`processResources` expansion and a unit test assert that `plugin.yml` /
`paper-plugin.yml`, Velocity `@Plugin`/metadata, jar names, and `CHANGELOG.md`
top heading all agree.

## 3. Workflows

### Paper feature work (`master`)

```text
git switch master && git pull
git switch -c feat/<topic>
# implement + tests + docs in the same commits
./gradlew :platform:paper:build :common:test :api:test :storage:test
# open PR to master → CI (Paper) must be green → squash merge
```

### Velocity feature work (`velo`)

```text
git switch velo && git pull
git switch -c feat/velo-<topic>
./gradlew :platform:velocity:build :common:test :api:test :storage:test
# PR to velo → CI (Velocity) must be green → squash merge
```

### Shared change

Implement on `master` (shared modules are authoritative there), then sync to
`velo` by merging the shared commit(s) or cherry-picking them. Never edit shared
modules only on `velo` without porting back to `master` in the same working day.

### Release (see `plans/release-plan.md`)

1. Version bump PR on `master` (and `velo` if included): `gradle.properties`,
   `CHANGELOG.md`, docs.
2. CI green on both branches.
3. Run the `prepare-release` workflow (manual dispatch, input `version`, `platforms`).
   It creates the version branch, merges `velo` when requested, pushes it, opens
   no PR, and lets `release.yml` run on the version branch/tag.
4. `release.yml` re-verifies version, branch, tests, artifacts and checksums,
   creates the tag, publishes the GitHub Release.

## 4. CI/CD branch filters

| Trigger | Workflow | Jobs |
|---|---|---|
| push / PR to `master` | `ci.yml` | shared + Paper modules, JDK 21 & 25 |
| push / PR to `velo` | `ci.yml` | shared + Velocity modules, JDK 21 & 25 |
| push / PR touching shared paths | `ci.yml` | both platform test suites |
| push to `\d+\.\d+\.\d+` version branch | `ci.yml` + `release-verify.yml` | all modules, artifact content check |
| push tag `v*` / release workflow_dispatch | `release.yml` | verify → build → sign/checksum → publish release |
| PR touching build files/deps | `dependency-review.yml` | dependency review |

GitHub-hosted runners only. No self-hosted infrastructure.

## 5. Deletion / rewrite rules

- Never force-push `master`, `velo`, version branches, or tags.
- Never delete historical version branches or release tags.
- Feature branches may be deleted after merge.
- Any exception requires explicit maintainer authorization recorded in the PR.
