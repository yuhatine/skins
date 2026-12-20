# Branching Strategy Redesign — Plan

Date: 2026-12-20. Status: plan (implementation follows in this same change set).
Supersedes the version-branch model in `plans/git-branching-strategy.md`
(`X.Y.Z` merged-platform branches); that document is retained as history and marked
superseded. The released `1.0.0` branch and tag `v1.0.0` are frozen historical
artifacts and are never renamed, moved or deleted.

## 1. Verified current state (2026-12-20)

| Branch | Tip | Contents | Role today |
|---|---|---|---|
| `master` | `b50df9c` | shared modules + `platform/paper` | Paper development + shared code |
| `velo` | `fb15776` | shared modules + `platform/paper` + `platform/velocity` | Velocity development (full tree) |
| `1.0.0` | `4f0e872` | full tree | released version branch (legacy naming), immutable |
| tag `v1.0.0` | `cfaa6d2` (annotated → commit `cfaa6d2` on `1.0.0`) | — | published release `YuhaSkins 1.0.0` |

No `dev` branch exists. CI triggers cover `master`, `velo` and the legacy version
branch pattern. Release validation (`scripts/release/verify-release.sh`) is
platform-agnostic and requires a single `X.Y.Z`-named version branch — it must be
made platform-aware.

## 2. Proposed branch architecture

| Branch | Type | Purpose | Created from | Merges into | Retired when |
|---|---|---|---|---|---|
| `master` | permanent | **Main source of truth.** Canonical full tree (shared code + all platform modules). Base for stable releases and for new version branches. | — (exists) | — | never |
| `dev` | permanent | Integration + prerelease branch. Features, fixes, experiments and Velocity integration land here first; alpha/beta/RC builds are tagged from it. | `master` | `master` (at stable release) | never |
| `velo` | permanent | Velocity-specific development branch. Staging area for Velocity work that is not yet ready for integration. | `master` (exists) | `dev` (integration), synced *from* `master`/`dev` to stay connected | never |
| `paper-X.Y.Z` | release (per platform/version) | Release-ready Paper code for that version; version metadata bumped; only stable Paper releases are tagged here. | `master` (release point) | receives deliberate merges from `master` while it is the *newest* Paper branch; immutable after `paper-vX.Y.Z` is published | never (historical snapshot) |
| `velo-X.Y.Z` | release (per platform/version) | Release-ready Velocity code for that version; version metadata bumped; only stable Velocity releases are tagged here. | `master` (release point, after Velocity work is integrated) | same policy as `paper-X.Y.Z` | never |
| `feature/<topic>` | temporary | Isolated feature development, opened against `dev` | `dev` | `dev` | deleted after merge |
| `fix/<topic>` | temporary | Isolated bug fix, opened against `dev` (or `master` for fixes that must skip prerelease) | `dev` (or `master`) | `dev` (or `master`) | deleted after merge |
| `hotfix/<platform>-X.Y.Z` | temporary | Urgent fix for a *published* release | `paper-X.Y.Z` / `velo-X.Y.Z` | the same version branch as a patch bump, then `master` + `dev` | deleted after release |

No `release/*` branches: version branches already fulfil that role; adding another
layer would be duplication. Additional branch types may be introduced only with a
plan update.

## 3. Ownership and source of truth

- **Shared code** (`api`, `common`, `storage`, `build-logic`, docs, CI): `master` is
  the source of truth. Changes are made on `master` (or via `dev` → `master`) and
  synced into `velo` by merging `master` into `velo`.
- **Paper platform** (`platform/paper`): developed on `master`.
- **Velocity platform** (`platform/velocity`): developed on `velo`; integrated into
  `dev` → `master` when it must ship with the shared tree.
- One-time migration performed by this change: `velo` is merged into `dev`, and `dev`
  into `master`, so `master` becomes the canonical **full** tree (shared + Paper +
  Velocity). From then on, `paper-X.Y.Z` and `velo-X.Y.Z` both branch from `master`
  and differ from it only by their release-point version-bump commit; the platform
  release workflow publishes the artifact of the branch's platform only.

## 4. Lifecycle and merge flow

```text
feature/* or fix/* ──► dev ──► master ──► paper-X.Y.Z ──► paper-vX.Y.Z (stable Paper release)
                          │              └────────────► velo-X.Y.Z  ──► velo-vX.Y.Z (stable Velocity release)
velo (Velocity work) ─────┘
     ▲    │
     └────┴── master/dev synced into velo periodically (velo stays connected)
```

- **Prerelease flow**: `dev` → tag `paper-vX.Y.Z-alpha.N|-beta.N|-rc.N` (and/or
  `velo-vX.Y.Z-…`) → prerelease GitHub Release (marked `prerelease`). Prerelease tags
  are always cut from `dev`; stable tags never are.
- **Stable flow**: when the prerelease is validated, `dev` is merged into `master`
  (version metadata already final), then `prepare-release` creates `paper-X.Y.Z` /
  `velo-X.Y.Z` from `master`, each with a version-bump commit if needed, and the
  platform release workflows tag + publish from those branches.
- **Velocity integration**: Velocity work merges `velo → dev` (never directly into
  `master` except for urgent, reviewed velocity fixes), so integration and prerelease
  validation always happen on `dev`.
- **Hotfix flow**: `hotfix/<platform>-X.Y.Z` branched from the affected released
  branch → fix + patch bump → new patch version branch `paper-X.Y.(Z+1)` /
  `velo-X.Y.(Z+1)` → tag + release → fix merged back into `master` and `dev`.
  The released branch itself is never modified.
- **Synchronization of the newest version branch**: while `paper-X.Y.Z` is the newest
  Paper version branch and its tag is not yet published, deliberate merges from
  `master` are allowed (cherry-picked or merged, CI-gated). After `paper-vX.Y.Z` is
  published the branch becomes an immutable snapshot; further fixes require a new
  patch version branch. Older branches are never synced with `master`.
- **Conflict policy**: merges are performed by a maintainer; conflicts are resolved
  favouring `master` for shared code and the platform branch for platform-specific
  files. CI must be green on the merged result before pushing. Circular merges
  (`master → velo → master` without changes) are avoided by only syncing when there
  are eligible commits (`git log --oneline velo..master` non-empty for shared paths).

## 5. Version and tag naming

| Kind | Tag | Branch | Published artifact |
|---|---|---|---|
| Stable Paper | `paper-vX.Y.Z` | `paper-X.Y.Z` | `YuhaSkins-Paper-X.Y.Z.jar` |
| Stable Velocity | `velo-vX.Y.Z` | `velo-X.Y.Z` | `YuhaSkins-Velocity-X.Y.Z.jar` |
| Paper prerelease | `paper-vX.Y.Z-alpha.N` / `-beta.N` / `-rc.N` | `dev` | `YuhaSkins-Paper-X.Y.Z-alpha.N.jar` |
| Velocity prerelease | `velo-vX.Y.Z-alpha.N` / … | `dev` | `YuhaSkins-Velocity-X.Y.Z-alpha.N.jar` |
| Patch releases | same pattern, `Z` incremented (< 10, then minor bump) | `paper-X.Y.Z` / `velo-X.Y.Z` (new patch branch from the released branch) | as above |

- Legacy tag `v1.0.0` and legacy branch `1.0.0` remain valid historical references;
  the release workflow accepts them for re-validation but refuses to re-publish
  (the release already exists).
- A release is refused if any tag named `v<version>` or `<platform>-v<version>` for
  that version already exists (duplicate version numbers are ambiguous).

## 6. GitHub Actions enforcement

| Workflow | Enforcement |
|---|---|
| `branch-rules.yml` (new) | On every push and PR: branch names must match the convention; on version-branch pushes the branch version must equal `gradle.properties`; on `paper-*` pushes `platform/paper` must exist, on `velo-*` pushes `platform/velocity` must exist. PRs to `master` must originate from `dev`, `velo`, `feature/*`, `fix/*`, `hotfix/*`; PRs to `dev` from `feature/*`, `fix/*`, `velo`, `master`. Failures print the exact rule violated. |
| `release.yml` (rewritten) | Platform-aware: tag `paper-v…`/`velo-v…` (and prerelease suffixes) must point at the tip of the matching version branch (`paper-X.Y.Z`/`velo-X.Y.Z`) or of `dev` for prereleases; only that platform's artifact is built/published; stable vs prerelease distinguished by the version suffix (`prerelease: true` for alpha/beta/rc); duplicate version numbers refused; legacy `v1.0.0` re-publication refused. |
| `prepare-release.yml` (rewritten) | Creates `paper-X.Y.Z` from `master` and/or `velo-X.Y.Z` from `master` with a version-bump commit, validates syntax + uniqueness (branch and tag), requires artifacts before pushing. |
| `ci.yml` | Triggers extended to `dev` and the new version-branch patterns. |
| `compatibility.yml`, `dependency-review.yml` | Triggers extended to `dev`; otherwise unchanged. |

Repository settings that cannot be enforced by workflows (documented for manual
configuration): branch protection on `master`/`dev`/`velo` (require PR + green CI),
protection/lock on published version branches, tag immutability rules, and
restricting force-pushes. GitHub rulesets are the recommended mechanism.

## 7. Migration of existing branches

| Existing | Action | Rationale |
|---|---|---|
| `master` | Retained; gains the Velocity platform via the one-time integration merge | Required by "master is the canonical codebase" |
| `velo` | Retained unchanged as the Velocity development branch | Already matches the target role |
| `1.0.0` | Retained, frozen, documented as a legacy released snapshot | Contains published release history; renaming/deleting would destroy the historical mapping to `v1.0.0` |
| tag `v1.0.0` + release | Untouched | Published history is never rewritten |
| `dev` | **Created** from `master` | New required branch |

No force-pushes, no history rewrites, no branch deletion.

## 8. Testing and verification

- `scripts/release/verify-release.sh` gains platform awareness + prerelease support;
  `scripts/release/test-verify-release.sh` is extended (target: 25+ scenarios) —
  verified locally.
- `scripts/branch/validate-branch.sh` implements the branch-naming/metadata rules as
  a locally runnable script; `scripts/branch/test-validate-branch.sh` covers the
  cases (verified locally).
- `./gradlew clean build` green; Paper + Velocity smoke scripts re-run.
- Workflow syntax validated with a YAML parser; actual workflow runs verified by
  pushing to `master`/`velo` and observing the runs (evidence recorded in the final
  report). Anything not executed is reported as unverified.

## 9. Trade-offs and resolved conflicts

- *"Newest version branch tracks master" vs "released snapshot immutable"*: resolved
  by making immutability start at tag publication. The newest branch may receive
  deliberate master merges only while unreleased; after tagging it is frozen. This
  satisfies "newest branch stays synchronized" without ever silently changing a
  published release.
- *"master is canonical"* vs *"master was Paper-only"*: resolved by the one-time
  integration merge (`velo` → `dev` → `master`).
- *"Platform-specific release branches"* vs *"shared tree"*: version branches contain
  the full tree but their release workflow publishes exactly the artifact of their
  platform; the branch name also encodes the platform for unambiguous tagging.
