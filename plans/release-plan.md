# Release Plan — YuhaSkins

## 1. Version sequence

Strict: `1.0.0, 1.0.1, … 1.0.9, 1.1.0, … 1.1.9, 1.2.0, …`.
Patch never reaches 10. Version lives in `gradle.properties` (`version=1.0.0`) and
is expanded into all descriptors; a verification test and a release preflight
assert consistency across Gradle, `plugin.yml`, `velocity-plugin.json`, docs
badges (where versioned), `CHANGELOG.md`, jar names, git tag and release title.

## 2. Artifacts per release

| File | Platform | Notes |
|---|---|---|
| `YuhaSkins-Paper-<ver>.jar` | Paper 1.21.x–26.x, Folia | `plugin.yml` (or `paper-plugin.yml`), `folia-supported: true`; contains no Velocity classes |
| `YuhaSkins-Velocity-<ver>.jar` | Velocity 4.4.x | `velocity-plugin.json`; contains no Bukkit/Paper classes |
| `SHA256SUMS` | — | SHA-256 of each jar |
| `release-verification.txt` | — | commit SHA, CI run URL, test matrix summary |

Attach nothing else as a production asset (no `-sources`, no `-dev`, no
`-all`). If only one platform is ready, only that jar is attached and the release
notes say so explicitly.

## 3. Pre-release checklist (all must be true before tagging)

- [ ] All Definition-of-Done items for the included platforms verified with evidence.
- [ ] `./gradlew clean build` green locally and in CI on the version branch.
- [ ] Smoke tests passed on the target Paper versions (1.21.1, 1.21.11, 26.4.1)
      and Folia (current target) and Velocity 4.4.1 for the release commit.
- [ ] `CHANGELOG.md` has the section for this version with date.
- [ ] Docs updated in the same commits (`docs/`, `README.md`, `plans/` if decisions changed).
- [ ] Artifact content checks passed (no cross-platform classes, descriptors, versions).
- [ ] No TODOs or placeholder implementations in release code; `grep -rn "TODO\|FIXME"` reviewed.
- [ ] Security checklist (Stage 9) complete; `docs/security.md` final.
- [ ] Tag does not already exist locally or remotely; version branch does not exist.

## 4. Release procedure

1. **Bump**: PR to `master` (and `velo` when Velocity is included) updating
   `gradle.properties`, `CHANGELOG.md`; merge after CI.
2. **Sync shared changes** from `master` to `velo` if needed; CI on `velo` green.
3. **Dispatch `prepare-release.yml`** with `version`, `source-branch=master`,
   `merge-velo=true|false`. It creates branch `<version>` from `master`, merges
   `velo` when requested, verifies the merged build, pushes the version branch,
   creates signed tag `v<version>` on it and pushes the tag.
4. **`release.yml`** runs on the tag, repeats all gates, builds and verifies the
   jars, checks the tag has not been published, creates the GitHub Release with
   notes and assets.
5. **Post-release verification**: download the attached jars from the Release page,
   compare SHA-256 with `SHA256SUMS`, confirm `unzip -p jar plugin.yml` shows the
   version, confirm the Release page lists the expected assets.
6. Announce / update README download links if they point at `releases/latest`.

Historical version branches and tags are never rewritten. A broken release is
fixed by publishing the next patch version, never by re-tagging.

## 5. Changelog format (`CHANGELOG.md`)

```markdown
# Changelog

## [1.0.0] - 2026-12-XX
### Added
- …
### Changed
- …
### Fixed
- …
```

Keep-a-Changelog structure; every release adds a section at the top; `Unreleased`
section is used on `master` between releases.

## 6. Compatibility statement in release notes

Release notes always include the verified table (`plans/compatibility-matrix.md`)
with the status of each target for that release: **Tested** (automated/real server)
vs **Compiled only** vs **Not tested**, plus known limitations (manual client
checks, Bedrock environments, etc.). No claim of compatibility without at least a
smoke test on that environment.

## 7. Rollback

A published release with a defect is never deleted or re-tagged. Publish the next
patch with the fix, and mark the previous release notes as superseded if needed.
