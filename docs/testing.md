# Testing

Three levels plus manual acceptance. No test is reported as passing if it was skipped.

## Unit tests (run on every build)

- `common`: `ValidatorsTest` (username/URL/SSRF), `SkinUrlValidatorAsyncTest`
  (async DNS: public/private IPv4+IPv6/loopback/ULA/2001:db8/IPv4-mapped, DNS
  failure, hard timeout, executor saturation, concurrency), `SkinServiceUrlNonBlockingTest`
  (proves `applyUrl` never blocks the calling thread while DNS is pending),
  `SkinServiceConcurrencyTest` (atomic single-flight: same-player overlap, different
  players, release after success/failure/sync-throw, stale release, `forgetPlayer`
  during in-flight), `TexturePropertyParserTest`,
  `TextRendererTest` (MiniMessage/legacy/hex/smallcaps/escaping), `AsyncTtlCacheTest`
  (TTL, bounds, single-flight, negative caching), `MojangClientTest` and
  `MineSkinClientTest` (stub HTTP servers: success, 404, 429, 500, timeouts, headers),
  `SkinServiceTest` (selection, caching, negative caching, single-flight, join-sync
  revision semantics, library save/delete/pagination, failure mapping).
- `storage`: `SkinRepositoryContractTest` on SQLite (migrations, selections,
  revisions, cross-instance serialisation, library ownership/pagination, unavailable
  path handling), `MigrationRunnerTest` (fresh/upgrade/idempotent/failing migration,
  concurrent migrators), `StorageExecutorTest` (bounded queue saturation, rejection
  latency, shutdown with pending tasks), `MojangClientTest`/`MineSkinClientTest`,
  plus dialect/settings unit tests.
- `api`: descriptor/consistency tests are executed by `verifyReleaseMetadata`.

## Integration tests

- `MysqlRepositoryTest` / `PostgresqlRepositoryTest` — the same repository contract
  against real MySQL 8.4 / PostgreSQL 16 containers via Testcontainers
  (`@Testcontainers(disabledWithoutDocker = true)`). They are **skipped** in the
  development sandbox (no Docker) and **passed in GitHub Actions CI on 2026-12-19**
  (CI runs on `master`, `velo` and the `1.0.0` version branch, JDK 21 and 25).
- Live API tests are driven by the `test-driver` plugin inside a real Paper server
  (see below), not by unit tests, to keep builds deterministic.

## Headless server smoke tests

`scripts/smoke/run-paper.sh <version>` (also `run-folia.sh`, `run-velocity.sh`):

1. Download the server jar from the Fill API v3 (checksum verified).
2. Install YuhaSkins (+ CI driver on Paper), start headless with a flat world.
3. Wait for startup, run console commands, stop cleanly.
4. Assert: `YuhaSkins enabled`, `Storage ready`, `DRIVER: PASS` (Paper),
   `available: true` (Velocity), no SEVERE/exceptions from YuhaSkins, database file
   present.

Verified results (development sandbox):

| Server | Result |
|---|---|
| Paper 1.21.6 | PASS (`dialogs=false`, anvil fallback, PE not initialised) |
| Paper 1.21.11 | PASS (16/16 live driver checks, dialogs=true, packetevents=true) |
| Paper 26.4.1 | PASS (dialogs=true, packetevents=true) |
| Velocity 4.4.1 | PASS (storage ready, status command healthy) |
| Folia 1.21.11 / 26.3 | harness ready; runs when `compatibility.yml` is dispatched (not yet run) |
| MySQL 8.4 / PostgreSQL 16 | PASS in GitHub Actions CI (Testcontainers contract suite, 2026-12-19) |
| GitHub Actions CI (`master`, `velo`, `1.0.0`) | PASS: build+tests on JDK 21 & 25, API-drift guard against paper-api 26.4.1, Velocity module build (JDK 25), smoke 1.21.6 / 1.21.11 / 26.4.1 |
| Purpur 1.21.11 / 26.4.1 | PASS (local + GitHub Actions 50600983839; 16/16 driver checks; 26.4.1 upstream-flagged experimental) |
| Leaf 1.21.11 / 26.3 | PASS (local + GitHub Actions 50600983839; 16/16 driver checks; 1.21.11 stable, 26.3 upstream-flagged experimental) |

## CI

`compatibility.yml` runs the fork matrix (Paper/Purpur/Leaf/Folia) via the unified
`scripts/smoke/run-server.sh` harness; fork availability is probed against the
forks' official APIs so unsupported combinations and infrastructure failures are
visible skip notices rather than plugin failures.

`ci.yml` (build/tests on JDK 21 + 25, API-drift guard, Paper smoke matrix,
**Velocity runtime smoke**, artifact upload),
`compatibility.yml` (nightly/manual Paper matrix driven by the validated `versions`
input + optional Folia matrix),
`dependency-review.yml` (actions pinned to commit SHAs),
`release.yml` (identity validation → verify-release.sh → build → smoke → publish),
`prepare-release.yml` (version branch creation with validations).
All third-party actions are pinned to immutable commit SHAs.

## Manual acceptance (required before release)

Cannot be automated headlessly and must be checked with a real Minecraft client:

1. Open the main GUI; verify layout, materials, textures and lore.
2. Enter a MineSkin URL via the Dialog UI (1.21.7+) and the Anvil UI (1.21.1/1.21.6).
3. Enter a premium username; verify the correct skin renders for the actor and
   other players, and that it persists after rejoin.
4. Library: heads render correctly, pagination works at the boundaries, delete
   confirmation works, other players' entries are not visible/interactive.
5. PlaceholderAPI placeholders in chat/tab.
6. en_US and id_ID messages.
7. Bedrock player (Geyser+Floodgate network) visible to Java players.
8. Velocity network: change on server A, switch to server B, skin persists.
9. No visible stutter during concurrent skin changes; no log spam.
