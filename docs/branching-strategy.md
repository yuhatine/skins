# Branching Strategy

This document describes the **implemented** branching system. The rules below are
enforced by `scripts/branch/validate-branch.sh` (run locally and by the
`branch-rules` GitHub workflow) and by the release workflows
(`scripts/release/verify-release.sh`). Anything CI does not enforce is marked
*(manual)*.

Related: [release process](release-process.md) · [production readiness](production-readiness.md) ·
`plans/branching-strategy.md` (design record).

## 1. Branch architecture

| Branch | Type | Purpose | Receives changes from |
|---|---|---|---|
| `master` | permanent | **Main source of truth** — canonical full tree (shared code + every platform module). Base for all release branches. | `dev` (at stable release), `velo` (sync), direct commits for small validated fixes *(PR + CI recommended)* |
| `dev` | permanent | Integration and **prerelease** branch. Features/fixes land here first; alpha/beta/RC tags are cut from it. | `master` (sync), `velo`, `feature/*`, `fix/*` |
| `velo` | permanent | Velocity-specific development branch. Staging area for Velocity work; synced with `master`/`dev` to stay connected. | `master`, `dev` (sync), direct Velocity work |
| `paper-X.Y.Z` | release | Release-ready Paper code for that version; `gradle.properties` carries the release version. Only stable Paper tags come from here. | controlled merges from `master` while newest; immutable after tag |
| `velo-X.Y.Z` | release | Release-ready Velocity code for that version. Only stable Velocity tags come from here. | same policy as `paper-X.Y.Z` |
| `feature/<topic>` | temporary | Isolated feature work | `dev` |
| `fix/<topic>` | temporary | Isolated bug fix | `dev` (or `master` for fixes that skip prerelease) |
| `hotfix/<platform>-X.Y.Z` | temporary | Urgent fix for a published release | becomes a patch version branch, then `master` + `dev` |

No `release/*` branches: the platform version branches already fulfil that role.

## 2. Naming conventions (enforced)

| Pattern | Meaning |
|---|---|
| `master`, `dev`, `velo` | permanent branches |
| `paper-X.Y.Z`, `velo-X.Y.Z` | stable release branches per platform/version |
| `feature/<topic>`, `fix/<topic>` | `<topic>`: lowercase letters, digits, dashes |
| `hotfix/<platform>-X.Y.Z` | `<platform>`: `paper` or `velo` |

Rejected: any other name (CI fails with the convention printed).

## 3. Development lifecycle

```text
feature/* or fix/* ──► dev ──► master ──► paper-X.Y.Z ──► tag paper-vX.Y.Z ──► Paper release
                          │              └────────► velo-X.Y.Z  ──► tag velo-vX.Y.Z ──► Velocity release
velo (Velocity work) ─────┘
     ▲    │
     └────┴── master/dev synced into velo periodically
```

1. Work happens on `feature/*` / `fix/*` (or directly on `velo` for Velocity work).
2. Changes integrate into **`dev`** and are validated there.
3. **Prereleases** (`alpha` → `beta` → `rc`) are tagged from `dev`:
   `paper-v1.1.0-alpha.1`, `velo-v1.1.0-rc.1`, … (published as GitHub *prereleases*).
4. When validated, `dev` is merged into `master` (stable release point).
5. `prepare-release.yml` creates `paper-X.Y.Z` / `velo-X.Y.Z` from `master` with a
   version-bump commit and builds the platform artifacts.
6. The release workflow tags `paper-vX.Y.Z` / `velo-vX.Y.Z` and publishes the
   platform artifact.

## 4. Release lifecycle

1. Verify tests on `dev` (CI green).
2. Determine the new version (`X.Y.Z`; patch component never reaches 10 — bump minor
   instead).
3. Dispatch `prepare-release.yml` (`platform=paper|velocity|both`, `version`).
   It refuses: reused version branches, already-released versions (any tag
   convention), invalid syntax, missing `CHANGELOG.md` section, failing builds.
4. Tag-push or dispatch the release workflow (`release.yml`); it re-validates the
   full identity chain, builds, smoke-tests and publishes.
5. After the tag is published, the version branch is an **immutable historical
   snapshot**.

### Patch releases

For a defect in a published release: branch `hotfix/<platform>-X.Y.Z` from the
released branch (`paper-X.Y.Z`), apply the fix, bump the patch component
(`X.Y.(Z+1)`, or minor bump when `Z = 9`), push it as the new patch version branch
`paper-X.Y.(Z+1)`, tag and release. The fix is then merged back into `master` and
`dev`. The originally released branch is never modified.

## 5. Version-branch synchronization policy

The requirement "the newest version branch stays synchronized with master" and
"released branches are immutable snapshots" are reconciled by **immutability starting
at tag publication**:

- While `paper-X.Y.Z` is the newest Paper version branch and `paper-vX.Y.Z` is not
  yet published, deliberate merges from `master` are allowed (CI-gated).
- Once the tag is published, the branch is frozen. Further fixes ship as a patch
  release (new branch, new tag) — nothing is silently added to a published release.
- Older version branches are never synced with `master` and never modified.

## 6. Tag naming

| Kind | Tag | Cut from | GitHub release |
|---|---|---|---|
| Stable Paper | `paper-vX.Y.Z` | `paper-X.Y.Z` | stable |
| Stable Velocity | `velo-vX.Y.Z` | `velo-X.Y.Z` | stable |
| Paper prerelease | `paper-vX.Y.Z-alpha.N` / `-beta.N` / `-rc.N` | `dev` | prerelease |
| Velocity prerelease | `velo-vX.Y.Z-alpha.N` / … | `dev` | prerelease |
| Legacy (1.0.0 only) | `v1.0.0` | legacy branch `1.0.0` | stable |

A version number is released at most once: the release workflow refuses a release if
any tag for that version (`v…`, `paper-v…`, `velo-v…`) already exists.

## 7. Hotfix propagation

```text
paper-1.0.0 ──► hotfix/paper-1.0.0 ──► paper-1.0.1 (patch branch) ──► tag paper-v1.0.1 ──► release
                    │                                                        │
                    └──────────────► master ──► dev (backport) ◄──────────────┘
```

## 8. Common operations

```bash
# Start a feature
git switch -c feature/skin-cache dev
# …work, then push and open a PR to dev

# Integrate Velocity work (on velo)
git switch velo && git merge --no-ff feature/velocity-something
# then open a PR velo → dev (or merge locally)

# Cut a stable release
gh workflow run prepare-release.yml -f platform=both -f version=1.1.0
gh workflow run release.yml -f platform=paper  -f version=1.1.0 -f branch=paper-1.1.0
gh workflow run release.yml -f platform=velocity -f version=1.1.0 -f branch=velo-1.1.0

# Tag a prerelease from dev
git switch dev
git tag -a paper-v1.1.0-rc.1 -m "Release candidate 1"
git push origin paper-v1.1.0-rc.1   # release workflow runs and publishes a prerelease

# Hotfix a published Paper release
git switch -c hotfix/paper-1.0.0 paper-1.0.0
# …fix, bump patch version in gradle.properties…
git switch -c paper-1.0.1 && git push -u origin paper-1.0.1
git tag -a paper-v1.0.1 && git push origin paper-v1.0.1
```

## 9. Rules for contributors

- Never commit directly to `master` / `dev` without CI validation *(PR + CI
  recommended; branch protection configured manually in GitHub settings)*.
- Never open PRs against `paper-X.Y.Z` / `velo-X.Y.Z` — they receive changes only via
  controlled merges or `prepare-release.yml`.
- Never force-push any branch; never move or delete release tags.
- Version branches are never reused: a new version gets a new branch.
- Keep `velo` connected: merge `master`/`dev` into it periodically; never develop
  shared-code fixes only on `velo` (port them back or work on `master`/`dev`).

## 10. Creating new platform version branches

Automated path: dispatch `prepare-release.yml` (`platform=paper|velocity|both`,
`version=X.Y.Z`, `source-branch=master`). The workflow creates the branch, applies
the version bump commit, builds the platform artifact, and pushes only on success.

Manual path (equivalent):

```bash
git switch -c paper-1.1.0 master
echo "version=1.1.0" > gradle.properties
git commit -am "Release paper-1.1.0 (version 1.1.0)"
./gradlew build && git push -u origin paper-1.1.0
```

## 11. GitHub configuration (manual)

The following must be configured in GitHub repository settings; workflows cannot do
it:

1. **Branch protection for `master`** — require PRs + green `CI`/`branch-rules`.
2. **Branch protection for `dev` and `velo`** — required checks recommended.
3. **Push restrictions for released version branches** (`paper-*`, `velo-*`, `1.0.0`)
   — restrict to release administrators or lock them (rulesets).
4. **Tag rules** — prevent deletion/moving of published tags.
5. Keep GitHub-hosted runners only (no self-hosted runners are used or allowed).
