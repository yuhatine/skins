# Development

Repository: https://github.com/yuhatine/skins
License: GPL-3.0 · Package: `cv.yuhatine.skins` · Authors: OC, Yuhatine
Inspired by SkinsRestorer and BedrockSkinRestorer (independent projects, no affiliation).

## Layout

```
api/          public interfaces and records (no implementation deps)
common/       validators, texture parser, caches, HTTP clients, SkinService, text, config
storage/      HikariCP + JDBC repositories, SQL dialects, migrations
platform/
  paper/      Paper/Folia plugin (GUI, input, commands, hooks, PacketEvents bridge)
  velocity/   Velocity module (login profile, sync relay, commands)
test-driver/  CI-only smoke driver plugin (never shipped)
build-logic/  Gradle convention plugins
scripts/smoke/ headless server smoke tests
plans/        research, architecture and process plans
docs/         user and developer documentation
.github/workflows/  CI, compatibility, dependency review, release
```

## Branch strategy

| Branch | Purpose |
|---|---|
| `master` | Paper platform development (authoritative for shared modules) |
| `velo` | Velocity platform development (branched from `master`) |
| `1.0.0`, `1.0.1`, … | Version branches: merge of `master` + `velo` at release; one per production version, never deleted |

Rules:
- Paper-only commits land on `master`, Velocity-only commits on `velo`; shared-module
  changes are synced selectively (never blind auto-merge).
- Version branches are created by the release workflow (`prepare-release`), tested by
  CI, tagged `v<version>` and published as a GitHub Release. A version branch is
  **immutable after its release has been published**: fixes for a released version
  ship in the *next* version (branch + tag), created from release-ready `master`/`velo`
  source. Historical version branches and tags are never rewritten, reused or deleted.
- Development flow: `feature/*`/`fix/*` → `dev` → `master` → version branches.
  Velocity work: `velo` → `dev` → `master`. Shared fixes flow `master` → `velo`
  (merge); released version branches are never modified.
- Version numbers: `1.0.0 → 1.0.9 → 1.1.0 → …`; the patch component never reaches 10.
  `gradle.properties` is the source of truth; `verifyReleaseMetadata` checks it
  against `plugin.yml`, `CHANGELOG.md` and the Velocity descriptor.

## Local workflow

```bash
./gradlew build                       # compile + unit tests (all modules)
./gradlew :platform:paper:shadowJar   # Paper artifact
./gradlew :platform:velocity:shadowJar
./gradlew spotlessApply               # formatting
./gradlew :platform:paper:compatCompile   # API-drift guard against paper-api 26.4.1
bash scripts/smoke/run-paper.sh 1.21.11   # headless Paper smoke test (downloads the server)
bash scripts/smoke/run-folia.sh 26.3      # headless Folia smoke test
bash scripts/smoke/run-velocity.sh 4.4.1  # headless Velocity smoke test
```

Requires network access (server jars are downloaded from the Fill API v3 and
dependency repositories) and about 1 GB free heap during the smoke tests.

## Conventions

- Java 21 bytecode for the Paper/shared modules (must run on Paper 1.21.x / Java 21);
  the Velocity module compiles and targets Java 25 because Velocity 4.x runs on Java 25.
- No Lombok, no reflection for normal operation (reflection is confined to
  `DialogSupport` probes and version gating).
- Platform API first; PacketEvents only for refresh verification/correction.
- All player-facing strings come from `i18n/*.yml` via `Messages`; GUI strings from
  `gui.yml`.
- Asynchronous operations return `CompletableFuture` and never throw into caller
  threads; failures are typed `SkinApiException` with a reason.
- Update `plans/` and `docs/` in the same change as the code they describe.

## Adding a message key

1. Add it to `platform/paper/src/main/resources/i18n/en_US.yml` (and `id_ID.yml`).
2. Use it through `Messages`/`Failures`; never inline text in commands or GUI code.

## Adding a command node

Declare it in `plugin.yml` (`permissions`), document it in `permissions.yml` and
`docs/permissions.md`, check it in `SkinCommand`, and add tab completion.
