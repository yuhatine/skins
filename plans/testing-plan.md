# Testing Plan — YuhaSkins

No test is reported as passing unless it actually ran. Environment-dependent tests
that cannot run in the current sandbox are clearly marked and executed in GitHub
Actions where the environment is available, or listed as manual verification.

## 1. Test pyramid

| Level | Tooling | Runs on | Scope |
|---|---|---|---|
| Unit | JUnit 5, AssertJ | every push/PR, local | pure logic: validators, parsers, caches, pagination, repositories (SQLite in-memory/file), config, message formatting, permission model, texture handling |
| Integration (in-process) | JUnit 5 + Testcontainers (MySQL 8, PostgreSQL 16) + SQLite temp file | GitHub Actions (Docker available on ubuntu-latest), local when Docker present | migrations, repositories, cross-instance sync semantics (two repository instances on one DB), concurrent writes/revision ordering |
| HTTP contract tests | JUnit 5 + JDK `HttpServer` stub (deterministic) + optional live smoke profile | unit always; live only manual/opt-in | Mojang client and MineSkin client request shape, timeouts, 429 backoff, retry, error mapping, single-flight, SSRF validator |
| Platform smoke tests | real Paper/Velocity/Folia jars started by a test harness script (bash) in CI | GitHub Actions | plugin enables, commands register, GUI opens (via console/RCON-free driver plugin), no exceptions on enable/disable |
| Network tests | Docker Compose: MySQL/PostgreSQL + Velocity + 2 Paper backends (+ optional Geyser/Floodgate) | GitHub Actions (manual dispatch / nightly) | cross-server persistence, Velocity install, Bedrock visibility |
| Manual acceptance | checklist run by a human on a real client | before 1.0.0 release | visual skin correctness, Dialog/Anvil UX, GUI look, PlaceholderAPI output |

## 2. Unit test inventory (must exist before a stage is "done")

**Validation & parsing**
- `UsernameValidatorTest`: valid/invalid lengths, characters, unicode, whitespace.
- `SkinUrlValidatorTest`: scheme, host allowlist, credentials, IP literals, private
  ranges (IPv4/IPv6), ports, fragments, punycode/IDN, overlong URLs, encoded tricks.
- `TexturePropertyTest`: base64 decode, JSON parse, SKIN URL host check, slim model
  detection, size limits, missing signature handling, malformed input.
- `LegacyAndMiniMessageTest`: `&`/`§` codes, `&#RRGGBB`, `<#RRGGBB>`, gradients,
  literal `<` preservation, mixed legacy-in-minimessage, prefix not smallcapped.
- `PlaceholderSubstitutionTest`: `%yuhaskins_*%` substitution, unknown placeholders
  left untouched when PAPI absent.
- `ConfigLoaderTest`: defaults, missing keys, invalid values → fallback + warning,
  env var substitution, secret redaction.
- `MessageBundleTest`: en_US default, id_ID, missing key fallback to en_US, no
  hardcoded user-facing strings (scan command/GUI classes for string literals
  passed to `sendMessage`).

**Domain / logic**
- `SkinSelectionServiceTest`: select/reset/apply dedupe, revision increments,
  cache-vs-DB precedence (stale cache never wins), single-flight coalescing.
- `CacheTest`: TTL expiry, max size eviction, negative caching, concurrency.
- `PaginationTest`: empty library, 1 item, exact page boundary, last page partial,
  out-of-range page clamping, no duplicates across pages, page-size changes.
- `PermissionMatrixTest`: command→permission mapping, ownership rules.
- `RateLimitBackoffTest`: Retry-After header, relative next, default backoff.
- `MineSkinClientTest` (stub server): success, 400 invalid image, 429 with retry,
  500 retry limit, timeout, malformed JSON, missing signature.
- `MojangClientTest` (stub server): name→UUID found/not found (204), profile with
  properties, unsigned fallback rejection, 429, timeout.

**Storage (SQLite real file; MySQL/PostgreSQL via Testcontainers)**
- `MigrationTest`: fresh DB, idempotent re-run, older-plugin-vs-newer-schema guard.
- `PlayerRepositoryTest`, `SkinRepositoryTest`, `LibraryRepositoryTest`: CRUD,
  uniqueness, FK cascades/set-null, transaction rollback on failure.
- `RevisionOrderingTest`: two repository instances against one DB: A writes rev 1,
  B reads, A writes rev 2, B writes (must yield rev 3, not overwrite with stale 1);
  join-sync reads newer revision.
- `CleanupTest`: unreferenced textures only removed after retention window.

**Artifact checks**
- `PluginDescriptorTest`: version consistency (gradle.properties == plugin.yml ==
  velocity-plugin.json == CHANGELOG top), permissions declared, api-version,
  folia-supported, softdepends list.
- `JarContentTest` (build task): Paper jar contains no `com/velocitypowered`
  classes and no Velocity descriptor; Velocity jar contains no `org/bukkit` /
  `io/papermc` classes; no test classes; no secrets.

## 3. Platform smoke harness (`scripts/smoke/`)

Reproducible bash harness driven by env vars (`MC_VERSION`, `PAPER_BUILD`,
`JAVA_BIN`, `SERVER_TYPE=paper|folia|velocity`):

1. Download server jar from Fill API v3 (checksum verified) into `test-runtime/`.
2. `eula=true`, `online-mode=false`, minimal `server.properties`, `-Xmx512M`.
3. Drop the built YuhaSkins jar (and PacketEvents if required, PlaceholderAPI, etc.)
   into `plugins/`.
4. Start headless, wait for `Done (`, send console commands via stdin, stop cleanly.
5. Assert log has no `ERROR`/`Exception` from `cv.yuhatine.skins`, plugin listed in
   `/plugins`, and a small companion **test-driver plugin** (built from
   `test-driver/` only in CI, not shipped) can open the GUI for a fake player or
   invoke API methods.

Matrix in CI (`compatibility.yml`, GitHub-hosted, `workflow_dispatch` + nightly):
Paper 1.21.1, 1.21.6, 1.21.11, 26.1.2, 26.4.1; Folia 1.21.11 and 26.3;
Velocity 4.4.1. Tests requiring a real Minecraft client (skin visually applied,
Dialog UI, Anvil UI) cannot be automated headlessly and are listed in the manual
acceptance checklist.

## 4. Network / acceptance test harness (GitHub Actions)

`docker compose` with:
- `mysql:8` and `postgres:16` services,
- `velocity` (4.4.1) with `platform:velocity` jar,
- `paper-lobby` and `paper-survival` (same Paper version) with `platform:paper` jar
  and `player-info-forwarding-mode: modern`, shared MySQL,
- optional `geyser` + `floodgate` on the proxy.

Automated checks use a driver plugin + console: set skin via API on server A, assert
DB revision, simulate player move (driver re-runs join-sync on server B with the
same UUID via API), assert server B resolves the same texture hash. Real two-client
movement is a manual acceptance step.

## 5. Acceptance checklist mapping (spec §20)

| # | Acceptance item | How verified | Automated? |
|---|---|---|---|
| 1 | Open main GUI | driver plugin calls open; inventory holder/title asserted | partial (headless) + manual |
| 2 | Enter MineSkin URL | stub/live API test + dialog handler unit test | API: yes; UI: manual |
| 3 | Enter premium username | Mojang stub + handler unit test | API: yes; UI: manual |
| 4 | Correct skin received | texture hash equality tests + manual client check | partial + manual |
| 5 | Skin persists after reconnect | repository + join-sync test; manual | yes + manual |
| 6 | Persists after switching backends | cross-instance DB test + compose network test | yes (CI compose) |
| 7 | Library heads display correctly | unit test of profile property on ItemMeta (Paper API mock/server) | partial + manual |
| 8 | Pagination | `PaginationTest` + GUI snapshot tests | yes |
| 9 | Dialog API on supported versions | smoke on 1.21.7+/26.x; manual client | partial + manual |
| 10 | Anvil fallback on older versions | smoke on 1.21.1/1.21.6; manual client | partial + manual |
| 11 | PlaceholderAPI placeholders | unit + Paper smoke with PAPI installed | yes |
| 12 | en_US / id_ID translations | `MessageBundleTest` + reload test | yes |
| 13 | DB failure handled safely | fault-injection tests (pool closed/unreachable) | yes |
| 14 | Bedrock skins visible | Geyser/Floodgate compose test where feasible; manual | partial + manual |
| 15 | No main-thread blocking | watchdog test: stub HTTP server sleeps 3 s, assert no tick > 100 ms while request in flight (driver plugin measures) | yes |

## 6. What is explicitly NOT claimed

- Visual rendering of skins on a real Minecraft client is not verifiable in this
  sandbox and will be marked "manual verification required" unless performed.
- Folia "real" compatibility is claimed only after the Folia smoke server starts
  the plugin and the driver exercises scheduler paths on Folia (not just Paper).
- Velocity multi-server claims only after the compose network test runs in CI.
