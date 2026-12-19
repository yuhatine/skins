# Implementation Roadmap — YuhaSkins

A stage is complete only when every acceptance criterion is met and its tests have
actually run (output recorded in the PR/commit or `docs/`). Dependencies are listed
per stage. If research changes a decision, the affected plan is updated in the same
change.

Legend: **[P]** = unit/automated test required, **[I]** = integration/server test
required, **[M]** = manual verification required, **[D]** = docs updated in same commit.

---

## Stage 0 — Environment & repository setup (complete when approved)

Tasks: environment audit (`plans/environment-audit.md`), GitHub repo creation,
Gradle wrapper 9.9.4 with checksum, `.gitignore`, GPL-3.0 LICENSE, initial commit
of plans on `master`.

Acceptance: audit recorded; repo exists and is empty of conflicting history; wrapper
verified; `plans/git-branching-strategy.md` presented before creating `velo`/version branches.

## Stage 1 — Research, architecture & planning

Tasks: `plans/research.md`, `architecture.md`, `compatibility-matrix.md`,
`database-design.md`, `packet-design.md`, `bedrock-integration.md`, `gui-design.md`,
`command-design.md`, `security-review.md`, `performance-plan.md`, `testing-plan.md`,
`ci-cd-plan.md`, `release-plan.md`, `implementation-roadmap.md`,
`git-branching-strategy.md`. Present findings and risks for approval.

Acceptance: every plan exists, sources recorded, decisions justified with rejected
alternatives, open risks listed. **No production code before this is approved.**

## Stage 2 — Project foundation (branch `master`)

Dependencies: Stage 1 approval.

Tasks:
- Gradle multi-module skeleton: `build-logic` convention plugins, version catalog
  `gradle/libs.versions.toml`, `settings.gradle.kts` (foojay toolchain resolver).
- Modules: `api`, `common`, `storage`, `platform:paper` (compile against
  `paper-api 1.21.11-R0.1-SNAPSHOT`, Java 21 toolchain). `platform:velocity` and
  `platform:paper` versions come from the catalog.
- Spotless/Checkstyle (or spotless only) formatting convention, JUnit 5, AssertJ.
- Logging facade, config loader (`config.yml`, `database.yml`, `cache.yml`,
  `gui.yml`, `integrations.yml`, `i18n/*.yml`), env-var substitution, redaction.
- i18n bundle + `TextRenderer` (MiniMessage/legacy/hex/PAPI substitution hooks).
- Scheduler abstraction (`common`) + Paper implementation (Folia-aware).
- `plugin.yml` descriptor, main plugin class with Lifecycle-free classic enable,
  `/skin help` skeleton command, CI `ci.yml` initial version.

Acceptance: `./gradlew build` green on JDK 21 and 25; Paper smoke server (1.21.11
and 26.4.1) loads plugin, `/skin help` responds with localized message from en_US
and id_ID; `MessageBundleTest`, `ConfigLoaderTest`, `LegacyAndMiniMessageTest`,
`PluginDescriptorTest` pass; CI green on push. **[P][I][D]**

## Stage 3 — Skin engine

Dependencies: Stage 2.

Tasks:
- `SkinTexture` model + `TexturePropertyValidator` + base64/JSON parsing.
- `MojangClient` (username → UUID via documented endpoint; profile textures via
  sessionserver `?unsigned=false`; timeouts, 429 backoff, User-Agent).
- `MineSkinClient` (`POST /v2/generate` per research; API key header, rate-limit
  handling, retries, error mapping).
- `SkinUrlValidator` (https, allowlist, SSRF rules).
- Caches (bounded, TTL, single-flight) for name→UUID, profile, URL→texture.
- `SkinSelectionService` (select/clear/reset/update, dedupe by texture hash).
- Storage layer: `Database`/`DataSource` (HikariCP), `SqlDialect`,
  `MigrationRunner`, repositories (`PlayerRepository`, `SkinRepository`,
  `LibraryRepository`), SQLite first; MySQL/PostgreSQL in same code path.
- `PlayerJoinSyncService` (revision-based join sync) + selection revision writes.

Acceptance: unit tests for validators, clients (stub HTTP), caches, selection
service, repositories on SQLite; Testcontainers MySQL/PostgreSQL repository tests
in CI; live smoke (opt-in) of Mojang lookup for "Notch" recorded. **[P][I][D]**

## Stage 4 — GUI & input

Dependencies: Stage 3.

Tasks:
- `gui.yml` schema + validator + default layout; `TextRenderer` item builder.
- Main menu (url / username / library / info), click routing via holder state.
- Input abstraction: `DialogInputProvider` (Paper Dialog API, runtime-guarded) and
  `AnvilInputProvider` (safe anvil menu, no item loss/duplication).
- Saved skin library GUI: async paged queries, texture heads from stored property,
  pagination, delete confirmation, ownership checks, snapshot validation.
- Processing state + duplicate-submit rejection.

Acceptance: `PaginationTest`, GUI layout validation tests, anvil/dialog handler
unit tests; smoke server: driver plugin opens main menu and library, no exceptions;
1.21.1/1.21.6 smoke uses Anvil path, 1.21.11/26.4.1 uses Dialog path; manual client
check of both UIs. **[P][I][M][D]**

## Stage 5 — Commands, permissions, public API, events

Dependencies: Stage 4.

Tasks: full command tree with tab completion, permission nodes with defaults,
console handling, all messages via i18n; `api` module (`YuhaSkinsApi` accessor via
Bukkit ServicesManager, `SkinHandle`, `SkinApi`, `LibraryApi`, events
`AsyncYuhaSkinChangeEvent` / `YuhaSkinChangedEvent`); PlaceholderAPI expansion.

Acceptance: `PermissionMatrixTest`, command parser tests, `PlaceholderSubstitutionTest`,
PAPI smoke with PlaceholderAPI installed; `/skin help` lists every command; docs
for commands/permissions/api/placeholderapi. **[P][I][D]**

## Stage 6 — Database, Velocity & cross-server sync

Dependencies: Stages 3–5. Creates `velo` branch from `master` at this point (after
shared foundation is stable and approved).

Tasks (Paper side): plugin messaging channel `yuhaskins:sync` publish/receive;
`/skin admin database status`, cache commands; graceful shutdown; failure handling.
Tasks (Velocity side, on `velo`): `platform:velocity` module with `@Plugin`,
config, storage (shared DB only), login profile handling (apply stored skin to
GameProfile if API allows, otherwise rely on backend join-sync + message relay),
`yuhaskins:sync` relay, `/yuhaskins` admin commands on proxy, velocity-plugin.json.

Acceptance: cross-instance revision tests; Docker compose network test in CI:
selection on backend A visible on backend B; Velocity loads the plugin; docs
`velocity.md`, `installation.md` updated with jar placement. **[P][I][D]**

## Stage 7 — Bedrock integration (Floodgate/Geyser)

Dependencies: Stage 6 (needs proxy + backend). Implementation approach follows
`plans/bedrock-integration.md` (consume Floodgate-provided textures property first;
only convert/upload when absent, via documented APIs, cached by skin hash).

Acceptance: plugin runs normally with Floodgate/Geyser absent (smoke tests still
pass); with Floodgate+Geyser present on the compose network, Bedrock player skin
resolution is exercised via API/driver test; manual client check where possible;
docs `bedrock-integration.md`, `floodgate.md`, `geyser.md`. **[P][I][M][D]**

## Stage 8 — Folia & compatibility hardening

Dependencies: Stages 4–7.

Tasks: run smoke harness across Paper 1.21.1, 1.21.6, 1.21.11, 26.1.2, 26.4.1;
Folia 1.21.11 & 26.3 (scheduler paths, entity scheduler, no main-thread
assumptions); PacketEvents on each version; resolve version-specific issues;
`compatibility.yml` final matrix; `compatibility-matrix.md` updated with real
statuses.

Acceptance: every row of the matrix has a recorded result; Folia smoke passes with
scheduler verification; no cross-platform class leaks. **[I][D]**

## Stage 9 — Optimization & security review

Dependencies: Stage 8.

Tasks: execute `plans/security-review.md` procedure; execute `plans/performance-plan.md`
measurements; thread dump checks; cache bounds; log redaction verification; dependency
review; write `docs/security.md`, `docs/performance.md`; fix findings.

Acceptance: security checklist complete with evidence; measured idle cost ≈ 0 (no
YuhaSkins repeating tasks, no listeners active when idle); documented results. **[P][M][D]**

## Stage 10 — Documentation, CI/CD completion & release 1.0.0

Dependencies: Stages 0–9.

Tasks: all `docs/*.md` files from the spec list; README (badges, matrix, install,
commands, permissions, database, velocity, bedrock, config, downloads, license,
authors, inspirations, non-affiliation note); `CHANGELOG.md` 1.0.0; `release.yml`,
`prepare-release.yml`, `dependency-review.yml`, `compatibility.yml` finalized;
version bump; release verification; publish v1.0.0.

Acceptance: CI green on `master` (and `velo`); version branch `1.0.0` created with
both platforms if both verified; tag `v1.0.0`; GitHub Release with
`YuhaSkins-Paper-1.0.0.jar`, `YuhaSkins-Velocity-1.0.0.jar` (if Velocity verified),
`SHA256SUMS`, notes; post-release download verification. Every Definition-of-Done
item either checked with evidence or reported as not done. **[P][I][M][D]**

---

## Critical path & risk gates

```text
0 → 1 → 2 → 3 → 4 → 5 → 6 → 7 → 8 → 9 → 10
                    └──────────────┘
                 (velo branch created at Stage 6;
                  can be created earlier for scaffolding only after approval)
```

Risk gates where work may need to loop back to planning:
- G1 (Stage 3): MineSkin v2 API contract or Mojang endpoint changes vs research.
- G2 (Stage 4): Dialog API behaviour on 1.21.7–1.21.11 vs 26.x.
- G3 (Stage 6): Velocity 4.4 profile modification capability at login.
- G4 (Stage 7): Floodgate skin property availability.
- G5 (Stage 8): Paper API drift between 1.21.11 and 26.4.1.
