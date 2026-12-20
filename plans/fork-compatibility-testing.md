# Fork Compatibility Testing Plan — Purpur & LeafMC

Date: 2026-12-20. All findings below verified against official sources on this date.

## 1. Verified fork facts (official sources, probed 2026-12-20)

### Purpur (PurpurMC)
- Project: https://purpurmc.org · GitHub: https://github.com/PurpurMC/Purpur
- API: `https://api.purpurmc.org/v2/purpur` — **probed live**:
  - Version list: includes 1.21, 1.21.1, 1.21.3–1.21.11, 26.1.2, 26.2, 26.3, 26.4, 26.4.1
    (current: 26.3).
  - Latest build: `GET /v2/purpur/<version>/latest` → JSON with `build`, `result`,
    `metadata.type` (`"experimental"` on the current 26.4.1 build), `md5`.
  - Download: `GET /v2/purpur/<version>/<build>/download` (HTTP 200, ~57.7 MB for
    1.21.11 build 2568).
- Java: follows Paper (1.21.x → Java 21; 26.x → Java 25).
- API: Paper API compatible (Purpur adds API on top; Bukkit/Paper plugins run natively).

### Leaf (Winds-Studio/Leaf)
- Project: https://leafmc.one · GitHub: https://github.com/Winds-Studio/Leaf
  (default branch `ver/26.3`; "A Paper fork … fully compatible with Spigot and Paper
  plugins"; includes all Purpur patches).
- Versions (api.leafmc.one): 1.21.4, 1.21.5, 1.21.6, 1.21.7, 1.21.8, 1.21.11,
  26.1.2, 26.2, 26.3. **No 1.21.1 and no 26.4 builds** — those combinations are
  unsupported, not skipped.
- Java: 1.21.11 → "Java 21+", 26.2/26.3 → "Java 25+" (per leafmc.one download page).
- Channels: **stable** vs **experimental** per build (e.g. 1.21.11 #185 stable,
  26.3 #39 experimental as of 2026-12-20).
- Distribution (verified by probing):
  - JSON API `https://dl.leafmc.one/v3/projects/leaf/...` is **Cloudflare-protected**
    (returns a challenge page to non-browser clients in this environment — a documented
    distribution-service limitation).
  - **Reliable alternatives verified**:
    1. GitHub Releases (official): `Winds-Studio/Leaf` tag `ver-<mcversion>` → asset
       `leaf-<mcversion>-<build>.jar` (e.g. `ver-1.21.11` → `leaf-1.21.11-186.jar`).
    2. Direct data host: `https://dl-data.leafmc.one/leaf/<mcversion>/<build>/leaf-<mcversion>-<build>.jar`
       (HTTP 200, ~84 MB for 1.21.11 #185) — only the *JSON* API is CF-protected,
       the data host is not.
- Leaf build numbers on GitHub Releases can differ from the leafmc.one site counter
  (e.g. GitHub `ver-1.21.11` #186 vs site #185) — the harness must read the build
  from the release metadata, not assume it.

## 2. Compatibility targets and matrix

| Server | Purpose | Versions tested (this task) | Java | Channel |
|---|---|---|---|---|
| Paper | baseline | 1.21.6, 1.21.11, 26.4.1 | 21 / 25 | release |
| Purpur | Paper fork | 1.21.11, 26.4.1 | 21 / 25 | 1.21.11 = success build; 26.4.1 = **experimental** (upstream-flagged) |
| Leaf | Paper fork | 1.21.11, 26.3 | 21 / 25 | 1.21.11 = **stable**; 26.3 = **experimental** (upstream-flagged) |

Selection rationale: YuhaSkins supports Paper 1.21.x–26.x; Purpur has no 1.21.6 build
(not in its version list) so 1.21.11 is the common Paper-family version; Leaf has no
1.21.6/26.4 builds — those combinations are marked **unsupported** (documented, not
silently skipped).

## 3. Server acquisition strategy (verified mechanisms only)

| Fork | Resolution | Integrity |
|---|---|---|
| Paper/Folia | `fill.papermc.io/v3/projects/<p>/versions/<v>/builds?limit=1` → URL + sha256 (existing harness) | sha256 verified |
| Purpur | `api.purpurmc.org/v2/purpur/<v>/latest` → build id + md5 → `…/<build>/download` | md5 verified |
| Leaf | GitHub API `repos/Winds-Studio/Leaf/releases/tags/ver-<v>` → latest asset `leaf-<v>-<b>.jar` (browser_download_url); fallback `dl-data.leafmc.one/leaf/<v>/<b>/leaf-<v>-<b>.jar` | sha256 computed and logged (no machine-readable official pin available through the unblocked endpoints — documented limitation) |

Unavailable mechanisms are never guessed: if a fork API is unreachable, the harness
emits `INFRASTRUCTURE-UNAVAILABLE` and the CI job is skipped with a visible reason
instead of being counted as a plugin failure.

## 4. Test architecture

Reuse the existing Paper smoke harness (real downloaded server, real plugin jar,
test-driver plugin, SQLite storage, log assertions). Generalize
`scripts/smoke/run-paper.sh` into `scripts/smoke/run-server.sh`:

- `run-server.sh <fork> <mc-version>` with fork-specific `resolve-server-jar()`.
- Thin wrappers kept for compatibility: `run-paper.sh`, `run-folia.sh`,
  `run-purpur.sh`, `run-leaf.sh`, `run-velocity.sh`.
- Java selection stays centralized: MC 26.x → Java 25, 1.21.x → Java 21
  (`JAVA_HOME_21_X64` / `JAVA_HOME_25_X64` in CI, toolchain dirs locally).
- Server jar renamed internally to `server.jar` (fork-neutral).
- Assertions unchanged: `YuhaSkins enabled`, `Storage ready`, `DRIVER: PASS`,
  `available: true | schema: 1`, SQLite DB created, no `SEVERE`/exceptions from
  `cv.yuhatine.skins`, clean shutdown.

## 5. Runtime smoke test scenarios (per fork)

1. Server downloads + starts successfully (bounded 240 s readiness, 420 s process).
2. YuhaSkins discovered in `plugins/`, loads without fatal errors.
3. Config files generated (`config.yml`, `database.yml`, …).
4. SQLite storage initializes (`schema: 1`, `available: true`).
5. Commands/permissions registered (`skin help`, `skin admin database status`,
   `skin info` respond).
6. test-driver executes 16 live API assertions (Mojang lookup, persistence,
   revisions, library, validation paths) inside the running fork.
7. Clean shutdown without errors; no YuhaSkins exceptions in logs.

**Honest scope**: this is *startup + API integration* testing. Player-join/quit/
skin-render behaviour needs a real client and is **not** automated; the test-driver
exercises the API surface (lookup, persistence, selection) without a connected
player. This distinction is documented, not glossed over.

## 6. GitHub Actions matrix

`compatibility.yml` gains a `validate-forks` plan job that probes each fork's API
and emits per-fork matrices of `{version, java, channel, available}`:

- `available=true` → smoke job runs (real test).
- version not offered by the fork → matrix entry `available=false, reason=unsupported`
  → job skipped with a visible summary line (never counted as pass or failure).
- fork API unreachable → `reason=infrastructure`, `::warning::` annotated, jobs
  skipped, summary states "not tested (fork API unavailable)" — infrastructure
  failures are distinguishable from plugin failures.
- Genuine smoke failures inside an available server fail the job normally.
- Timeout: `timeout-minutes: 30` per job. Logs uploaded on failure. Build once
  (`paper` build artifact), then all fork jobs download *their* server (server jars
  differ per fork/version; the plugin artifact is built once per run and cached via
  Gradle).

## 7. Failure handling

| Situation | Result |
|---|---|
| Fork version not offered upstream | job skipped, marked **unsupported** in summary |
| Fork API/download host unreachable | job skipped, marked **infrastructure** with `::warning::` |
| Server starts but YuhaSkins fails to enable | job **fails** (genuine compatibility failure) |
| test-driver assertions fail | job **fails** (genuine compatibility failure) |
| Server never becomes ready (fork regression) | job **fails** after bounded wait |

## 8. Documentation changes

- New: `docs/platform-compatibility.md` (matrix, methodology, limitations, how-to-run).
- Updated: `README.md` (link), `docs/testing.md` (fork suites), `docs/compatibility.md`
  (verified rows), `plans/fork-compatibility-testing.md` (this plan + completion status).

## 9. Known limitations

- Leaf JSON API is Cloudflare-protected for non-browser clients → harness uses
  GitHub Releases (official) with the direct data host as fallback.
- Purpur 26.4.1 and Leaf 26.3 builds are upstream-flagged **experimental**.
- Player-level behaviour (join/quit/render) is not automatable headlessly.
- No performance benchmarks: forks are not claimed to perform identically to Paper.
- GitHub-hosted runners only; Purpur/Leaf server downloads (~58–84 MB each) happen
  per job (Gradle cache covers the plugin build, not fork jars).

## 10. Implementation order

1. `run-server.sh` unified harness + wrappers + local Purpur/Leaf smoke runs.
2. `compatibility.yml` fork matrix + availability pre-check.
3. Documentation.
4. Full verification (`clean build`, all suites, CI green).

## Completion status (2026-12-20)

Implemented and executed:

- Unified harness `scripts/smoke/run-server.sh` (paper/folia/purpur/leaf) with
  per-fork official downloads, integrity checks, and a Leaf loader bootstrap pass.
  Wrappers kept: `run-paper.sh`, `run-folia.sh`, `run-purpur.sh`, `run-leaf.sh`.
- Local runs (all PASS, 16/16 driver checks each): Purpur 1.21.11, Purpur 26.4.1,
  Leaf 1.21.11, Leaf 26.3; Paper 1.21.11 re-verified after the refactor.
- GitHub Actions `compatibility.yml`: validated fork matrices with availability
  probing (unsupported → visible skip, API outage → infrastructure warning, genuine
  failures → job failure). Run
  [50600983839](https://github.com/yuhatine/skins/actions/runs/50600983839) green:
  Paper 1.21.11, Purpur 1.21.11/26.4.1, Leaf 1.21.11/26.3.
- Docs: `docs/platform-compatibility.md`, README link, testing/compatibility updates.

Not automated (documented limitations): player join/quit/render; performance
benchmarks; Folia smoke (harness ready, dispatch with `include_folia`).
