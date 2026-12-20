# Platform Compatibility

Terminology used on this page (each level implies the ones below it):

- **Builds successfully** — the plugin compiles against the API baseline.
- **Loads successfully** — a real downloaded server of that fork discovers the plugin,
  enables it without fatal errors, and generates its configuration/storage.
- **Startup tested** — load + storage + command registration + clean shutdown verified
  on a real downloaded server, with a live API driver executing 16 in-process checks
  (Mojang lookup, persistence, revisions, library operations).
- **Player functionality tested** — requires a real Minecraft client (manual acceptance
  checklist; not automated).

## Supported server platforms

| Platform | Role | Source |
|---|---|---|
| Paper | baseline | [papermc.io](https://papermc.io/) — Fill API v3 |
| Purpur | Paper fork compatibility | [purpurmc.org](https://purpurmc.org/) — api.purpurmc.org v2 |
| Leaf | Paper fork compatibility | [leafmc.one](https://leafmc.one/) — GitHub Releases (Winds-Studio/Leaf) + dl-data.leafmc.one |
| Folia | regionized threading | PaperMC Fill API v3 |
| Velocity | proxy (separate artifact) | PaperMC Fill API v3 |

Purpur and Leaf are **server targets**, not separate YuhaSkins release platforms: the
same `YuhaSkins-Paper-*.jar` is tested against them; no fork-specific plugin modules
exist.

## Tested combinations

Executed with `scripts/smoke/run-server.sh <fork> <version>` on 2026-12-20:
locally and in GitHub Actions run
[50600983839](https://github.com/yuhatine/skins/actions/runs/50600983839)
(headless real servers, 16/16 live API driver checks per run):

| Server | Minecraft | Java | Channel | Result |
|---|---|---|---|---|
| Paper | 1.21.6 | 21 | release | Startup + API tested (PASS — local + CI smoke matrix) |
| Paper | 1.21.11 | 21 | release | Startup + API tested (PASS — local + CI) |
| Paper | 26.4.1 | 25 | release | Startup + API tested (PASS — local + CI smoke matrix) |
| Purpur | 1.21.11 | 21 | build 2568 (success) | Startup + API tested (PASS — local + CI 50600983839) |
| Purpur | 26.4.1 | 25 | build 2668 (**experimental**, upstream-flagged) | Startup + API tested (PASS — local + CI 50600983839) |
| Leaf | 1.21.11 | 21 | build 186 (**stable**) | Startup + API tested (PASS — local + CI 50600983839) |
| Leaf | 26.3 | 25 | build 40 (**experimental**, upstream-flagged) | Startup + API tested (PASS — local + CI 50600983839) |
| Folia | 1.21.11 / 26.3 | 21 / 25 | — | harness ready, **not yet executed** |
| Velocity | 4.4.1 | 25 | release | Startup + API tested (PASS) |

Selection rationale: Purpur's version list contains no 1.21.6 build; Leaf's list
starts at 1.21.4 and has no 26.4 builds — those YuhaSkins-supported combinations are
**unsupported by the forks** (documented above), not skipped silently.

## Fork-specific findings

### Purpur
- Distribution: `api.purpurmc.org/v2/purpur/<version>/latest` → build id + **md5**
  (verified during download) → `/…/<build>/download`.
- The current 26.4.1 build is upstream-flagged `experimental`; the 1.21.11 build
  (2568) is a normal success build.
- No YuhaSkins code changes were required; the plugin enables and the full driver
  suite passes unchanged.

### Leaf
- Distribution: GitHub Releases (`Winds-Studio/Leaf`, tag `ver-<mcversion>`) are the
  reliable programmatic source; the JSON API (`dl.leafmc.one/v3/...`) is
  Cloudflare-protected for non-browser clients in this environment. The direct data
  host (`dl-data.leafmc.one/leaf/<v>/<build>/leaf-<v>-<b>.jar`) works as a fallback.
- **Two-stage loader**: Leaf 26.x ships a small loader jar; the first server start
  ("QuantumLeaper") downloads the real server libraries and exits. The smoke harness
  runs a bounded bootstrap pass before the actual test.
- **Channel caveat**: Leaf 26.3 builds are upstream-flagged *experimental* (no stable
  26.3 existed at test time); Leaf 1.21.11 #186 is **stable**.
- **Upstream bug observed (not a YuhaSkins bug)**: a stray
  `No key layers in MapLike[{}]` ERROR line appears in Leaf's own startup log —
  present with and without YuhaSkins installed.
- No YuhaSkins code changes were required; the plugin enables and the full driver
  suite passes unchanged.

## How to run the tests locally

```bash
./gradlew test :platform:paper:shadowJar :test-driver:jar
bash scripts/smoke/run-server.sh paper 1.21.11   # baseline
bash scripts/smoke/run-server.sh purpur 1.21.11  # Purpur fork
bash scripts/smoke/run-server.sh leaf 1.21.11    # Leaf fork
bash scripts/smoke/run-server.sh purpur 26.4.1   # Java 25 line (system JDK)
bash scripts/smoke/run-server.sh leaf 26.3       # Java 25 line (system JDK)
```

Requires network access (server jars are downloaded from the forks' official
distribution endpoints). Each run needs ~1 GB free heap and ~2 minutes.

## How GitHub Actions performs the checks

`compatibility.yml` (manual dispatch or weekly schedule):

1. A `validate-and-plan` job validates the requested Paper/Purpur/Leaf versions
   (syntax + official API probe) and emits per-fork matrices with
   `available`/`reason` per combination.
2. Smoke jobs run **only** for available combinations; unsupported combinations and
   fork-API outages produce visible skip notices in the job summary — they are never
   counted as tests and never blamed on the plugin.
3. Each job downloads the real server from the fork's official endpoint, installs the
   YuhaSkins artifact built in the same run, and executes the smoke assertions
   described above. Logs are uploaded as artifacts on failure.

## Known limitations

- **Player-level behaviour is not automated**: joining, skin rendering, and GUI
  interactions require a real Minecraft client (manual acceptance checklist in
  `docs/testing.md`).
- **Performance**: no comparative benchmarks between Paper and its forks were run;
  no performance-equivalence claims are made.
- **Leaf integrity**: no machine-readable official SHA-256 is available through the
  unblocked endpoints; the harness logs the computed digest of each download for
  manual comparison against leafmc.one.
- **Fork version skew**: forks may lag behind Paper releases (e.g. no Leaf 26.4 at
  test time); such combinations are documented as unsupported rather than tested.
