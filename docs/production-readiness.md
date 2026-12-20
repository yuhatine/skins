# Production Readiness Report

Status date: 2026-12-20. Remediation plan: `plans/production-readiness-remediation.md`.

## Fixed issues (implemented and verified)

| ID | Issue | Fix | Evidence |
|---|---|---|---|
| R1 | DNS resolution could block the calling (server) thread via `InetAddress.getAllByName` inside `SkinUrlValidator.validate` | Validation split into pure `validateSyntax` (no I/O) and `validateDnsAsync` (dedicated bounded executor, hard timeout, typed `DNS_FAILURE`); `SkinService.resolveUrl`/`applyUrl` now chain the DNS step asynchronously | `SkinUrlValidatorAsyncTest` (public/private IPv4+IPv6/loopback/ULA/2001:db8/IPv4-mapped/DNS failure/timeout/saturation/concurrency), `SkinServiceUrlNonBlockingTest` (proves `applyUrl` returns < 300 ms while DNS is pending), `ValidatorsTest` |
| R2 | Single-flight reservation was not atomic (check → run → put), unsafe generic casts, `forgetPlayer` could break a running reservation | Atomic CAS-loop slot claim (`ConcurrentHashMap<UUID, CompletableFuture<Void>>`), keyed release (stale releases are no-ops), synchronous-throw release, no unchecked casts, `forgetPlayer` no longer touches reservations; library save/delete now share the reservation | `SkinServiceConcurrencyTest` (7 deterministic latch-based tests) |
| R3 | Storage executor used an unbounded queue; rejected/shutdown work left futures **never completing** | Bounded `ThreadPoolExecutor` (AbortPolicy), rejection completes the returned future exceptionally with a typed `STORAGE_UNAVAILABLE` error, `close()` drains and completes every queued task exceptionally, tasks already running a transaction are never cancelled mid-statement | `StorageExecutorTest` (saturation, rejection latency, shutdown with pending tasks, idempotent close) |
| R4 | Migration ran without explicit transactions or per-database locking; concurrent init could fail on the schema-version PK | `MigrationRunner` with SQLite `BEGIN IMMEDIATE`, PostgreSQL advisory xact lock (transactional DDL), MySQL `GET_LOCK` + per-statement atomic DDL + last-step version row, idempotent version insert, failure leaves no version row and is re-runnable | `MigrationRunnerTest` (fresh, idempotent re-run, older-version upgrade, failed migration recovery, concurrent migrators, concurrent repository init); MySQL/PostgreSQL variants run in CI |
| R5 | Manual release dispatch could build from any ref; tag↔SHA↔branch unverified; Velocity artifact silently optional; checksums never verified; actions referenced by version tags | `scripts/release/verify-release.sh` validates version syntax, version-branch == HEAD == tag target, metadata, artifacts and checksums; `release.yml` and `prepare-release.yml` run it; both artifacts are mandatory; actions pinned to commit SHAs; release notes embed the commit SHA | `scripts/release/test-verify-release.sh` — 12/12 scenarios pass (matching tag, missing tag, stale tag, wrong branch, missing branch, bad metadata, invalid syntax, missing Velocity artifact, checksum mismatch, dispatch from wrong ref, artifacts OK ×2) |
| R6 | Velocity module was only compiled in CI, never run | `ci.yml` `velocity-smoke` job downloads Velocity 4.4.1, installs the artifact, starts headless with Java 25, verifies plugin load, storage init, `status` command and clean shutdown; logs uploaded on failure | `scripts/smoke/run-velocity.sh` (verified locally); CI job green on master/velo |
| R7 | `compatibility.yml` declared a `versions` input but used a hardcoded matrix | Input is parsed, syntax-validated, checked against the PaperMC Fill API and fed into `fromJSON(...)`; default matrix for schedules; skips are explained in the job summary | workflow YAML + plan step output |
| R8 | Folia: `correctiveRefresh` touched other players from the wrong region; packet sends ran on async threads | Hide/show per viewer on the viewer's entity scheduler; `yuhaskins:sync` publishes hop to the player's entity scheduler | Code audit + compile; Folia runtime verification pending (see below) |
| R9 | Artifact size ~23 MB unexplained | Measured per-dependency (`scripts/artifact-report.sh`); annotation-only `checker-qual` removed (−239 KB per artifact); SQLite natives + MySQL/PostgreSQL drivers + PacketEvents intentionally retained (offline-capable single artifact) | before/after sizes below |

## Remaining known limitations

1. **Folia runtime verification** — scheduling fixes are implemented and compile, but no
   Folia server has been started in this environment. `compatibility.yml`
   (`include_folia: true`) runs the Folia smoke harness on GitHub runners; until that
   run is green, Folia support is "implemented, runtime smoke pending".
2. **Velocity multi-server player switching** — the CI Velocity smoke test proves
   proxy startup/initialization/config generation/clean shutdown, but a real
   two-backend player-switching scenario is not automated. Shared-database revision
   semantics are covered by the MySQL/PostgreSQL contract tests.
3. **Real-client checks** — GUI rendering, skin visibility, Dialog/Anvil UX and
   PlaceholderAPI output require a real Minecraft client (manual acceptance checklist
   in `docs/testing.md`).
4. **MineSkin-side redirects** — YuhaSkins never fetches user URLs and its own client
   never follows redirects; what MineSkin does with a URL after we hand it over is
   governed by their service (they restrict redirect following to an allowlist of
   hosts).
5. **Artifact size** — ~23 MB remains dominated by intentionally bundled components:
   SQLite multi-platform natives (~13 MB uncompressed), MySQL driver + protobuf,
   PostgreSQL driver and PacketEvents. This preserves offline, zero-install
   deployment; optional per-driver splitting was evaluated and rejected for now
   (see `docs/database.md`).

## Tested platform versions

| Platform | Version | Evidence |
|---|---|---|
| Paper | 1.21.6 | headless smoke, Anvil input path |
| Paper | 1.21.11 | headless smoke + 16/16 live API driver checks |
| Paper | 26.4.1 | headless smoke, Dialog path, PacketEvents loaded |
| Folia | 1.21.11 / 26.3 | harness ready; smoke pending (see limitations) |
| Velocity | 4.4.1 | headless smoke (local + CI) |

## Tested Java versions

- Builds and tests run on **JDK 21** and **JDK 25** in CI (`ci.yml` matrix).
- Paper artifact: Java 21 bytecode (runs on Java 21 and Java 25 servers).
- Velocity artifact: Java 25 bytecode (Velocity 4.x requires Java 25).

## Database coverage

| Backend | Coverage |
|---|---|
| SQLite | full repository contract, migrations (fresh/upgrade/idempotent/failure/concurrent), executor rejection/shutdown — local + CI |
| MySQL 8.4 | repository contract + migrations via Testcontainers — CI only (2026-12-20, green) |
| PostgreSQL 16 | repository contract + migrations via Testcontainers — CI only (2026-12-20, green) |

## Velocity test coverage

- Runtime smoke (proxy startup, plugin enable, storage init, status command, clean
  shutdown): local + CI.
- Multi-backend player switching: **not automated**; revision semantics covered by
  database tests.

## Folia test coverage

- Scheduler-audit fixes applied (entity scheduler for player work, per-viewer
  scheduling, global scheduler for global state).
- Runtime smoke: pending until `compatibility.yml` runs with `include_folia: true`.

## Artifact sizes (before → after remediation)

| Artifact | Before | After | Delta |
|---|---|---|---|
| `YuhaSkins-Paper-1.0.0.jar` | 24,093,854 B | 23,854,640 B | −239,214 B (−1.0 %) |
| `YuhaSkins-Velocity-1.0.0.jar` | 23,761,068 B | 23,521,854 B | −239,214 B (−1.0 %) |

Removed: `org/checkerframework` (checker-qual, annotation-only). Kept deliberately:
SQLite natives, MySQL driver + protobuf, PostgreSQL driver, PacketEvents,
slf4j-api (small, avoids a hard dependency on platform logging shims).
Reproduce with `scripts/artifact-report.sh <jar>`.

## Release integrity guarantees

- Version branch `⟨version⟩` tip == built commit == tag `v⟨version⟩` == published
  artifacts (enforced by `scripts/release/verify-release.sh` in `release.yml`).
- Manual dispatch requires `version` + `branch` inputs where `branch == version`;
  dispatch cannot bypass the script checks.
- Existing tags are never moved; a stale tag fails the release.
- Both platform artifacts are mandatory; checksums are generated **and** verified.
- Third-party GitHub Actions are pinned to immutable commit SHAs.
