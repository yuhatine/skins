# Production Readiness Remediation Plan

Date: 2026-12-20
Baseline: `master` @ 6f7c47c, `velo` @ 4648d60, version branch `1.0.0` @ 4f0e872, tag `v1.0.0` @ cfaa6d2, GitHub Release v1.0.0 published.

Every finding below was re-verified against the current code on 2026-12-20 (file and
line references). Findings that did not reproduce are listed as such.

## Verified findings and root causes

### F1 — Synchronous DNS resolution on caller threads (critical) — CONFIRMED
- `common/.../validate/SkinUrlValidator.java`: `validate()` calls
  `resolver.resolve(host)` → `InetAddress.getAllByName(host)` synchronously; the JVM
  resolver has **no timeout** and can block for tens of seconds on a broken resolver.
- Call chain: `SkinService.resolveUrl()` (line ~99) invokes `urlValidator.validate(url)`
  **synchronously on the calling thread**; `applyUrl()` wraps `resolveUrl` inside the
  single-flight action, but the *first statements* of the action (URI parse + DNS) run
  on the thread that called `applyUrl` — i.e. the Paper main thread (GUI click /
  command) or a Velocity event thread.
- Additional defects found while verifying:
  - DNS failure maps to `BLOCKED_HOST` — players see "URL not allowed" for DNS
    outages (misleading, no useful localized error).
  - No distinction between "DNS failure" and "host blocked".
  - `HttpJsonClient` uses `Redirect.NEVER` (we never fetch user URLs ourselves), so
    redirects are **already safe in our own client**; MineSkin fetches the URL
    server-side (their redirect policy is theirs). This must be documented and
    covered by a regression test proving our client does not follow redirects.

### F2 — Non-atomic single-flight reservation (critical) — CONFIRMED
- `SkinService.singleFlight()` (lines 282–300): `get` → run action → `put`. Two
  concurrent callers can both observe "no pending request" and both run actions; the
  second `put` overwrites the first reservation and the first completion then removes
  the *second* reservation, allowing further overlap.
- Unsafe casts `CompletableFuture<T>` ⇄ `CompletableFuture<SkinApplyResult>` via
  `@SuppressWarnings("unchecked")`.
- `forgetPlayer()` removes the in-flight entry while an operation is running, which
  allows an overlapping request to start.
- A synchronous exception from `action.get()` leaves no reservation at all (correct
  outcome, but the release path is ad-hoc).

### F3 — Unbounded storage executor queue + lost futures (critical) — CONFIRMED
- `JdbcSkinRepository` uses `Executors.newFixedThreadPool(...)` → unbounded
  `LinkedBlockingQueue`.
- `query()`/`transaction()` call `executor.execute(...)` **without catching
  `RejectedExecutionException`**: after `close()` (or saturation with an aborting
  policy) the returned `CompletableFuture` is **never completed** — callers wait
  forever. Silent task loss.
- `close()` drains for 3 s but never completes queued futures if the drain times out.
- Worker count is derived (`max(2, maximumPoolSize/2)`) but undocumented; no queue
  bound; no explicit backpressure.

### F4 — Migration transaction/lock gaps — CONFIRMED (moderate)
- `migrate()` runs DDL in autocommit mode: SQLite/PostgreSQL DDL is transactional but
  never wrapped; MySQL DDL is non-transactional by nature.
- **Concurrent initialization race**: two instances initializing the same database can
  both pass `maxSchemaVersion` check and both insert the same `ys_schema_version` PK →
  constraint violation → storage marked unavailable (observed failure mode on MySQL).
- No per-dialect migration lock (SQLite `BEGIN IMMEDIATE`, MySQL `GET_LOCK`,
  PostgreSQL advisory lock).
- Version insert is not idempotent under races.
- Failure behaviour (no version row on failure → re-run next start) is correct but
  undocumented.

### F5 — Release integrity gaps — CONFIRMED
- `release.yml` (workflow_dispatch): builds from whatever ref was dispatched; no
  requirement that a version branch `<version>` exists; tag is created from the
  dispatched checkout without proving tag↔SHA↔branch relationship; Velocity artifact
  is **silently optional** (`if [ -f ... ]`); checksums are generated but never
  verified; no version-syntax validation; actions referenced by version tags
  (`@v5`, `@v4`) not pinned to SHAs.
- `prepare-release.yml`: creates the version branch but does not validate version
  syntax or that the tag does not already point elsewhere.

### F6 — Compatibility workflow ignores its input — CONFIRMED
- `compatibility.yml` declares a `versions` input but the matrix is hardcoded;
  `workflow_dispatch` cannot actually control what is tested.

### F7 — No Velocity runtime smoke test in CI — CONFIRMED
- `scripts/smoke/run-velocity.sh` exists and works locally (verified 2026-12-19) but
  CI never runs it; CI only compiles the Velocity module. Also the script always uses
  `java` from PATH (Java 25 required by Velocity 4.x) — must select `JAVA_HOME_25_X64`
  in CI.

### F8 — Folia scheduling audit findings — CONFIRMED (two real defects)
- `PacketEventsBridge.correctiveRefresh()` iterates `Bukkit.getOnlinePlayers()` and
  calls `viewer.hidePlayer/showPlayer` from the refreshed player's entity-scheduler
  context — on Folia that touches **other players' entities from the wrong region**.
  Must schedule per-viewer on each viewer's entity scheduler.
- `YuhaSkinsPlugin.onSkinChanged()` and `PlayerListener.onJoin()` call
  `syncChannel.publish()` → `player.sendPluginMessage(...)` **from async completion
  threads** — packet sends must be hopped to the player's entity scheduler.
- Other paths verified correct: input submission, GUI rendering, join sync, Bedrock
  grace-period check all hop via `PaperScheduler.entity/entityDelayed`; PlaceholderAPI
  resolution is non-blocking (`getNow`).

### F9 — Artifact size (~23 MB) — CONFIRMED, analysis required
- Drivers dominate: sqlite-jdbc ≈ 13 MB (multi-platform natives), mysql-connector-j ≈
  2.5 MB + bundled protobuf ≈ 2.5 MB, packetevents-api ≈ 5 MB, postgresql ≈ 1.1 MB,
  HikariCP ≈ 0.15 MB. Bundling is intentional (offline-safe single artifact; Paper's
  `libraries:` loader only resolves Maven Central and PacketEvents is not there).
- Deliverable: reproducible inspection script + measured report; only remove
  dependencies with evidence they are unused at runtime (e.g. duplicate
  `module-info.class`); keep offline installation working.

### Non-findings (checked, already correct)
- `HttpJsonClient` never follows redirects and has explicit connect/request timeouts.
- `AsyncTtlCache` is bounded and single-flight (separate from the service-level
  reservation).
- Repository ownership/visibility scoping, GUI click validation and `yuhaskins:sync`
  payload validation are in place.

## Remediation design

### R1 — Async DNS + SSRF hardening (common)
- Split validation: `SkinUrlValidator.validateSyntax(raw)` (pure, non-blocking:
  scheme/credentials/port/length/suffix/IP-literal checks) and
  `validateHostDnsAsync(host)` (DNS on a dedicated bounded executor with a hard
  timeout via `CompletableFuture.orTimeout`).
- `SkinUrlValidator` keeps its injectable `HostResolver`; the default resolver runs
  on the validator-owned bounded executor; DNS timeout default 5 s (configurable via
  constructor).
- `SkinService.resolveUrl()` runs syntax checks inline (pure CPU, no blocking) and
  the DNS check inside the async chain — the public API returns immediately while DNS
  is pending.
- New `SkinApiException.Reason.DNS_FAILURE` (additive, non-breaking); message key
  `errors.dns-failure` added to both i18n bundles; DNS internals are never included
  in player-visible messages (message contains only "temporary DNS failure").
- Redirect safety: our client never follows redirects (regression-tested). MineSkin's
  own fetch is server-side and out of our control — documented in `docs/security.md`.
  Because YuhaSkins never fetches user URLs, there is no "post-redirect
  revalidation" surface in our code; the SSRF check happens before any URL is handed
  to MineSkin.
- Tests: syntax matrix (public/private v4/v6/loopback/link-local/reserved), DNS
  failure, DNS timeout (resolver sleeping past the timeout), malformed host,
  concurrent async validations, "API returns without blocking while DNS pending"
  (latch-blocked resolver + latency assertion), redirect non-following test on
  `HttpJsonClient` (302 → private target is never fetched).

### R2 — Atomic single-flight (common)
- `ConcurrentHashMap<UUID, CompletableFuture<Void>>` reservation slots; claim via
  CAS loop (`get` → `putIfAbsent` / `remove(key, old)` when the observed slot is
  done). The running operation completes its slot (normally or exceptionally) and
  releases with `remove(player, slot)` — an old completion cannot remove a newer
  reservation because removal is keyed to its own slot instance.
- No generic casts (slots are `CompletableFuture<Void>`).
- Synchronous exceptions from the action complete the slot exceptionally and release
  it.
- `forgetPlayer()` no longer touches reservations (only caches/revision state) — an
  in-flight operation always runs to completion and releases its own slot.
- Tests: `SkinServiceConcurrencyTest` with latch-controlled actions — simultaneous
  same-player requests (exactly one executes, other gets `REQUEST_IN_PROGRESS`),
  different players proceed independently, release after success/failure/sync-throw,
  next request allowed after completion, old-completion-does-not-remove-newer
  reservation, `forgetPlayer` during in-flight does not break the reservation.

### R3 — Bounded storage executor (storage)
- `ThreadPoolExecutor` with documented worker count (derived from
  `maximumPoolSize`, `max(2, n/2)`), bounded `LinkedBlockingQueue`
  (default capacity 256, configurable via new `DatabaseSettings.queueCapacity`
  component with `0` → default), `AbortPolicy`.
- `query()`/`transaction()` catch `RejectedExecutionException` and complete the
  returned future exceptionally with `SkinApiException(STORAGE_UNAVAILABLE, …)`.
  **No caller-runs fallback** (would run JDBC on the server thread).
- `close()`: `shutdown()` → await drain (3 s) → `shutdownNow()` → drain the queue
  and complete every queued wrapper's future exceptionally (no silent loss, no
  partially executed transactions: queued tasks never started).
- Tests: saturation/rejection with an injected executor (package-private test
  constructor), rejected-future completeness, shutdown with pending tasks completes
  every future exceptionally, repeated init/shutdown, plus the existing SQLite
  contract suite; MySQL/PostgreSQL suites run in CI.

### R4 — Migration hardening (storage)
- Extract `MigrationRunner` (package-private) with per-dialect locking:
  SQLite `BEGIN IMMEDIATE` inside an explicit transaction; PostgreSQL
  `pg_advisory_xact_lock` inside a transaction; MySQL `GET_LOCK`/`RELEASE_LOCK`
  with DDL executed statement-by-statement and the version row written in its own
  transaction **only after all DDL succeeded**.
- Idempotent version insert (dialect upsert / `INSERT IGNORE`) so a lost race cannot
  fail initialization.
- Failure → no version row, `available = false`, clear log with the failing
  statement index; recovery = re-run next start (documented).
- Tests (SQLite local): fresh init, re-init idempotence, seeded older-version DB
  upgrade, failing migration (stub dialect with invalid DDL) leaves no version row,
  concurrent init of two repositories on one file. MySQL/PostgreSQL concurrency +
  failure tests run in CI via Testcontainers.

### R5 — Release integrity (workflows + script)
- New `scripts/release/verify-release.sh <version>` performing, against the checked
  out tree: version syntax (`^[0-9]+\.[0-9]+\.[0-9]+$`, patch ≤ 9), version branch
  `<version>` exists and `HEAD == origin/<version>`, tag `v<version>` either absent
  or pointing exactly at `HEAD` (never moved), Gradle metadata matches, both
  artifacts exist and `sha256sum -c SHA256SUMS` passes. Exits non-zero with an
  explicit reason otherwise.
- `release.yml`: tag push → checkout tag (build IS the tag's code, `GITHUB_SHA` is
  the tag target); manual dispatch → requires `version` + `branch` inputs, checks
  out `origin/<branch>`, verifies `HEAD == origin/<version>` … i.e. dispatch **must**
  target the version branch; both paths run `verify-release.sh` before publishing.
  Velocity jar now **required** (missing → fail). Checksums generated **and
  verified**. Notes include the release commit SHA.
- `prepare-release.yml`: validates version syntax, refuses existing version branch
  or tag, and requires the built artifacts before pushing the branch.
- Third-party actions pinned to commit SHAs (checkout/setup-java/upload-artifact/
  dependency-review/gradle actions).
- Local test harness `scripts/release/test-verify-release.sh`: builds temporary git
  repos covering correct branch/tag, wrong branch, missing tag, matching tag,
  mismatched tag, bad metadata, missing artifacts. No production release is created.

### R6 — Velocity runtime smoke test (CI)
- `scripts/smoke/run-velocity.sh`: select `JAVA_HOME_25_X64` in CI (Velocity 4.4.x
  needs Java 25), bounded waits, log capture.
- `ci.yml`: `velocity-smoke` job building the Velocity jar and running the script on
  GitHub-hosted runners; logs uploaded on failure.
- Honest scope: single-proxy startup/initialization/config-generation/shutdown only.
  Multi-backend player-switching is **not** automated; documented in
  `docs/velocity.md` and `docs/production-readiness.md`.

### R7 — Compatibility matrix fix
- `compatibility.yml`: `validate-versions` job parses the `versions` input (space
  separated), validates each token against `^[0-9]+\.[0-9]+(\.[0-9]+)?([0-9A-Za-z\-\.]*)$`
  and the Fill API v3, emits the JSON matrix; `paper`/`folia` jobs use
  `fromJSON(...)`; scheduled runs keep the default matrix; a summary job lists
  requested vs actually-tested versions and explains skips (Folia only on dispatch).
- Java runtime per version already selected inside `run-paper.sh`.

### R8 — Folia audit fixes
- `PacketEventsBridge.correctiveRefresh()`: per-viewer hide/show scheduled on each
  viewer's entity scheduler (`PaperScheduler.entity`), never cross-region direct
  access.
- `syncChannel.publish` call sites (`YuhaSkinsPlugin.onSkinChanged`,
  `PlayerListener.onJoin`) hop to the player's entity scheduler before
  `sendPluginMessage`.
- Repeatable verification: the existing Folia smoke harness
  (`scripts/smoke/run-folia.sh` + `compatibility.yml` `include_folia` input) —
  recorded as pending until actually executed.

### R9 — Artifact size investigation
- `scripts/artifact-report.sh <jar...>`: per-top-level-package byte totals, driver
  totals, duplicate-resource detection; output written to
  `build/reports/artifact-report.txt`.
- Measured before/after with the one evidence-backed exclusion (`module-info.class`
  duplicates) — drivers and PacketEvents are intentionally retained; documented in
  `docs/production-readiness.md`.

### R10 — Branching policy
- `1.0.0` branch and tag `v1.0.0` are frozen (already released). This remediation
  lands on `master` (shared + Paper) and is synced to `velo` (shared files only;
  Velocity-specific fixes live on `velo`). No new version branch is created in this
  task; the next one is cut from release-ready source when appropriate. Update
  `plans/git-branching-strategy.md` + `docs/development.md` to make the
  "version branch is immutable after release; shared fixes flow master → velo" rule
  explicit.

## Implementation order
1. R1 async DNS/SSRF (+tests)
2. R2 atomic single-flight (+tests)
3. R3 bounded executor (+tests)
4. R4 migrations (+tests)
5. R5 release integrity (+local script tests)
6. R7 compatibility matrix
7. R6 Velocity smoke in CI
8. R8 Folia audit fixes
9. R9 artifact investigation
10. R10 + docs
11. Final verification (`./gradlew clean build`, smoke scripts, CI green)

## Risks and compatibility
- Adding `SkinApiException.Reason.DNS_FAILURE` and `DatabaseSettings` components are
  additive; `DatabaseSettings` is internal (not public API) — call sites updated.
- The DNS executor is bounded; under saturation URL requests fail fast with a clear
  error instead of blocking threads.
- Removing the `forgetPlayer` reservation clear changes behaviour only in the
  plugin-disable path (operations now always run to completion and release their own
  slot).
- No public API signature changes; `SkinApi` untouched.
- Release workflow changes are validated by the local mock-repo test harness before
  any real release is cut; no existing release/tag/branch is modified.

## Completion status (2026-12-20)

All groups implemented on `master` (R1–R10, docs) and synced to `velo` (shared code
plus the Velocity-specific executor config and Java-25 smoke selection). The
released `1.0.0` branch and tag `v1.0.0` were not touched.

Verification recorded:
- `./gradlew clean build`: 110 tests, 0 failures (MySQL/PostgreSQL contract suites run
  in CI via Testcontainers).
- Paper smoke 1.21.6 / 1.21.11 / 26.4.1: PASS locally (1.21.11 also 16/16 live driver).
- Velocity runtime smoke: PASS locally and in CI (`velocity-smoke` job).
- Release validation harness: 12/12 scenarios.
- CI green: master run 50587019763, velo run 50587022307 (2026-12-20).

Still open (documented, not claimed):
- Folia runtime smoke (harness ready, requires `compatibility.yml` dispatch with
  `include_folia: true`).
- Multi-backend player-switching network test.
- Real-client visual/UX acceptance checklist.
