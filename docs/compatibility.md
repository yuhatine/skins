# Compatibility

Compatibility claims on this page reflect **actual executed test runs** — anything
not verified is listed as pending, with the reason. The CI workflow
(`.github/workflows/compatibility.yml`) tests real Paper servers headlessly with a
live API driver; its `versions` input controls which Paper versions are tested and
every requested version is validated against the PaperMC Fill API before the matrix
runs.

## Verified (actual runs)

| Platform | Version | Verification | Evidence |
|---|---|---|---|
| Paper | 1.21.11 (Java 21) | Headless smoke + 16/16 live API driver checks (GUI plumbing, Mojang lookup, persistence, revisions, library) | local smoke (2026-12-20), CI smoke matrix |
| Paper | 1.21.6 (Java 21) | Headless smoke — Anvil input path (`dialogs=false`), PacketEvents gracefully unavailable | local smoke (2026-12-20), CI smoke matrix |
| Paper | 26.4.1 (Java 25) | Headless smoke — Dialog path, PacketEvents loaded | local smoke (2026-12-20), CI smoke matrix |
| Velocity | 4.4.1 (Java 25) | Runtime smoke: plugin discovery, initialization, storage readiness, `status` command, clean shutdown | local smoke (2026-12-19/20) + `velocity-smoke` CI job |
| MySQL 8.4 | — | Repository contract + migration suite via Testcontainers | GitHub Actions CI (JDK 21 & 25), green 2026-12-20 |
| Purpur | 1.21.11 / 26.4.1 (Java 21/25) | Headless smoke + 16/16 live API driver checks | local runs 2026-12-20 (26.4.1 upstream-flagged experimental) |
| Leaf (Winds-Studio) | 1.21.11 / 26.3 (Java 21/25) | Headless smoke + 16/16 live API driver checks | local runs 2026-12-20 (1.21.11 stable; 26.3 upstream-flagged experimental) |
| PostgreSQL 16 | — | Repository contract + migration suite via Testcontainers | GitHub Actions CI (JDK 21 & 25), green 2026-12-20 |

## Compiled but not runtime-verified

| Target | Status | Reason |
|---|---|---|
| Paper 1.21.1, 1.21.3–1.21.5, 1.21.7–1.21.10, 26.1–26.3 | Compiled against paper-api 1.21.11; can be smoke-tested by dispatching `compatibility.yml` with a custom `versions` input | not every historical patch version is worth a runner session by default |
| Purpur / Leaf on other MC versions | Supported upstream, testable via the `purpur-versions` / `leaf-versions` dispatch inputs | not every combination is worth a runner session; forks do not build every Paper version |
| Folia 1.21.11 / 26.3 | Compiled (`folia-supported: true`, scheduler-audited code); Folia smoke harness (`scripts/smoke/run-folia.sh`) runs on manual dispatch with `include_folia: true` | no Folia server has been started in the development environment yet |
| Paper forks (Purpur, Pufferfish, …) | Expected to work (Paper API + PacketEvents support forks) | not tested |

## PacketEvents availability by server version

| Server | Bundled PacketEvents 2.15.1 | Consequence |
|---|---|---|
| Paper 1.21.11, 26.x | initialises | full refresh verification available |
| Paper ≤ 1.21.6 (older Adventure) | may fail to initialise (needs newer `net.kyori.adventure.text.object.ObjectContents`) | YuhaSkins logs a warning and continues with the Paper API only; `skin-refresh.mode: packets` still works (platform API) |

## Manual acceptance (cannot be automated headlessly)

1. Skin renders correctly on a real client (actor + other players).
2. Dialog UI on 1.21.7+/26.x and Anvil UI on 1.21.0–1.21.6.
3. Library heads render for offline players.
4. PlaceholderAPI placeholders in chat/tab.
5. Bedrock player (Geyser + Floodgate network) skin visible to Java players.
6. Two-backend Velocity network: skin change on server A persists after switching to
   server B.
