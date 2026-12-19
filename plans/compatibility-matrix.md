# Compatibility Matrix — YuhaSkins

Status legend:
- **Target** = declared compatibility target (must be verified before release).
- **Tested** = automated smoke/integration test passed on that exact environment (filled during Stage 8/10 with run URL).
- **Compiled** = builds against the API line, not yet run on a server.
- **Not tested** = explicitly unverified, not claimed.

Nothing in this matrix may be upgraded to **Tested** without a recorded CI run or
manual verification note.

## 1. Platforms and versions

| Platform | Version | Server Java | Dialog API | Input mode | Status (planning, 2026-12-19) | Verification method |
|---|---|---|---|---|---|---|
| Paper | 1.21, 1.21.1 | 21 | — | Anvil fallback | Target / Compiled | smoke `compatibility.yml` + manual client |
| Paper | 1.21.3–1.21.5 | 21 | — | Anvil fallback | Target / Compiled | smoke + manual |
| Paper | 1.21.6 | 21 | — (MC feature, no API) | Anvil fallback | Target / Compiled | smoke + manual |
| Paper | 1.21.7, 1.21.8 | 21 | 1.21.7+ | Dialog | Target / Compiled | smoke + manual |
| Paper | 1.21.9–1.21.11 | 21 | yes | Dialog | Target / Compiled | smoke + manual |
| Paper | 26.1 (26.1.2), 26.2, 26.3 | 25 | yes | Dialog | Target / Compiled | smoke + manual |
| Paper | 26.4.1 (latest, build 75 at audit) | 25 | yes | Dialog | Target / Compiled | smoke + manual |
| Folia | 1.21.x (1.21, 1.21.11 tested targets) | 21 | per MC version | depends | Target / Compiled | Folia smoke + scheduler-path driver test |
| Folia | 26.1–26.3 | 25 | yes | Dialog | Target / Compiled | Folia smoke |
| Velocity | 4.4.x (4.4.1 latest) | 25 | n/a | n/a (commands only) | Target / Compiled | compose network test |

Notes:
- Paper 1.21.11 and 1.21.1 are no longer marked "supported" by PaperMC's own
  version support page, but they remain valid compatibility targets per spec; the
  Fill API still serves builds and the jar still runs on Java 21.
- Paper 26.4.1 exists only as `-alpha` channel builds at audit time; the plugin
  supports it as the latest requested target and its API version is
  `26.4.1.build.75-alpha`.

## 2. Java / bytecode strategy

| Module | Compiled with | Produces | Runs on |
|---|---|---|---|
| `api`, `common`, `storage` | JDK 21 toolchain, `--release 21` | class file 65 | Java 21+ |
| `platform:paper` | JDK 21 toolchain, `compileOnly paper-api 1.21.11-R0.1-SNAPSHOT`, `--release 21` | class file 65 | Java 21 (Paper 1.21.x) and Java 25 (Paper 26.x) |
| `platform:velocity` | JDK 25 toolchain, `compileOnly velocity-api 4.4.1`, target Java 25 (Velocity 4 requires Java 25 to run; velocity-api declares JVM 25) | class file 69 | Java 25 (Velocity 4.4.x) |
| `compat-compile` check | JDK 25 toolchain, against `paper-api 26.4.1.build.75-alpha` / `velocity-api 4.4.1`, `--release 21` | not shipped | catches API drift before runtime |

Why not compile against 26.4.1 for everything: verified that `paper-api 26.4.1`
is class file 69; a jar compiled by a Java 25 toolchain would be class file 69 and
fail with `UnsupportedClassVersionError` on Paper 1.21.x (Java 21). Although JDK 25
`javac --release 21` can read the 69 dependency (verified locally), compiling
against 26.x gives no guarantee that called APIs exist on 1.21.x. Compiling against
the oldest supported API line (1.21.11) guarantees presence on 1.21.x; 26.x is
verified by compatibility-compile + runtime smoke tests. Dialog API signatures used
by YuhaSkins were checked to be identical in 1.21.11 and 26.4.1 (`Dialog.create`,
`DialogResponseView`). If runtime smoke reveals a 26.x-only break, the documented
fallback is to split a `platform:paper-modern` source set compiled against 26.4.1
and selected by version at runtime (see architecture.md §7).

## 3. Dependency compatibility

| Dependency | Version | Scope | Repo | Platform |
|---|---|---|---|---|
| `io.papermc.paper:paper-api` | `1.21.11-R0.1-SNAPSHOT` (pinned snapshot timestamp in catalog via resolution strategy) | compileOnly | repo.papermc.io | Paper |
| `com.velocitypowered:velocity-api` | `4.4.1` | compileOnly + annotationProcessor | repo.papermc.io | Velocity |
| `com.github.retrooper:packetevents-spigot` + `packetevents-api` | `2.15.1` | **shaded** (not on Maven Central) | repo.codemc.io | Paper |
| `com.github.retrooper:packetevents-velocity` | `2.15.1` | shaded | repo.codemc.io | Velocity |
| `me.clip:placeholderapi` | `2.12.3` | compileOnly (soft) | repo.extendedclip.com | Paper |
| `org.geysermc.floodgate:api` | `2.2.5-SNAPSHOT` (only snapshots published) | compileOnly (soft) | repo.opencollab.dev | Paper/Velocity |
| `org.geysermc.geyser:api` | `2.12.2-SNAPSHOT` (only snapshots published) | compileOnly (soft) | repo.opencollab.dev | Paper/Velocity |
| `com.zaxxer:HikariCP` | `7.1.0` | Paper `libraries:`; shaded (Velocity) | Maven Central | all |
| `org.xerial:sqlite-jdbc` | `3.55.0.0` | Paper `libraries:` | Maven Central | Paper |
| `com.mysql:mysql-connector-j` | `26.10.0` | Paper `libraries:` (Velocity shaded) | Maven Central | all |
| `org.postgresql:postgresql` | `42.7.15` | Paper `libraries:` (Velocity shaded) | Maven Central | all |
| `com.github.ben-manes.caffeine:caffeine` | `3.3.1` | Paper `libraries:` (Velocity shaded) | Maven Central | all |
| `com.google.code.gson:gson` | `2.15.0` (provided by Paper/Velocity at runtime) | compileOnly | Maven Central | all |
| `net.kyori:adventure-*` | provided by Paper / Velocity | compileOnly | repo.papermc.io | platforms |
| JUnit 5, AssertJ, Testcontainers | latest stable (JUnit 5.x/6.x stable, not milestone) | test | Maven Central | tests |

Library delivery decision (detailed in architecture.md §5): Paper `libraries:`
(Maven Central only — verified) for HikariCP/JDBC drivers/Caffeine; **PacketEvents
must be shaded** because it is not on Maven Central (verified 404). Velocity shades
its libs because Velocity has no library loader. Snapshot dependencies (Floodgate/
Geyser API, paper-api 1.21.11) are pinned and locked in `gradle.lockfile` /
version catalog with checksums verified in CI.

## 4. Server-side feature availability by version

| Feature | 1.21–1.21.6 | 1.21.7–1.21.11 | 26.1–26.4.1 | Folia 1.21–26.3 | Velocity 4.4.x |
|---|---|---|---|---|---|
| Main GUI (chest) | yes | yes | yes | yes (entity scheduler) | n/a (commands/admin; no GUI) |
| Input: Dialog API | no → Anvil | yes | yes | per MC version | n/a |
| Input: Anvil fallback | yes | yes (config toggle) | yes (config toggle) | yes | n/a |
| PlayerProfile skin apply | yes | yes | yes | yes (entity scheduler) | login profile injection (Velocity API) |
| PacketEvents refresh fallback | yes (2.15.1) | yes | yes | yes | optional/if required |
| PlaceholderAPI | yes | yes | yes | yes | no |
| Floodgate / Geyser hook | yes | yes | yes | yes | yes (proxy-side detection) |
| SQLite | yes | yes | yes | yes | not supported (shared DB required) |
| MySQL / PostgreSQL | yes | yes | yes | yes | yes |
| Folia schedulers | yes | yes | yes | yes | n/a |

## 5. Known limitations carried into implementation

- **Real client rendering** cannot be automated in this environment; skin
  visibility is covered by API-level assertions + a manual acceptance checklist
  that must be completed before release claims.
- **Paper forks** (Purpur, Pufferfish, etc.) are expected to work because they share
  Paper API and PacketEvents documents spigot-module support for forks, but they
  are **not tested** and will be listed as "expected, untested" in docs.
- **Velocity 4.4.x** is the only proxy target. BungeeCord/Waterfall is not supported.
- **Offline-mode servers**: Mojang lookups still work (username→UUID→profile), but
  server UUIDs differ from Mojang UUIDs; selections are keyed by the server UUID;
  documented in docs/troubleshooting.md.
- **Bedrock**: depends on Floodgate/Geyser presence; status determined in
  `plans/bedrock-integration.md`.
