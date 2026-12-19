# Building

## Prerequisites

- JDK 21 and JDK 25 (the Gradle toolchains download missing JDKs automatically via
  the Foojay resolver, so any single JDK 21+ works locally).
- No Gradle/Maven installation needed: the committed Gradle Wrapper (9.9.4) is the
  entry point.

## Commands

```bash
./gradlew build                        # all modules: compile + unit tests + spotless
./gradlew :platform:paper:shadowJar    # platform/paper/build/libs/YuhaSkins-Paper-<ver>.jar
./gradlew :platform:velocity:shadowJar # platform/velocity/build/libs/YuhaSkins-Velocity-<ver>.jar
./gradlew test                         # unit tests only
./gradlew :storage:test                # repository contract (SQLite locally; MySQL/PostgreSQL with Docker)
```

## Artifact composition

| Jar | Contents |
|---|---|
| `YuhaSkins-Paper-<ver>.jar` | `api` + `common` + `storage` + `platform/paper` + bundled PacketEvents 2.15.1 (spigot+api) + HikariCP + SQLite/MySQL/PostgreSQL drivers. No `com.velocitypowered` classes, no server classes, no Adventure/Gson (server-provided). |
| `YuhaSkins-Velocity-<ver>.jar` | `api` + `common` + `storage` + `platform/velocity` + PacketEvents velocity + HikariCP + drivers (Velocity module classes target Java 25; Velocity 4.x requires Java 25). No `org.bukkit`/`io.papermc` classes, no `com.velocitypowered` classes. |
| `test-driver-<ver>.jar` | CI-only driver plugin, never shipped |

Size note: the Paper jar is ~24 MB because the JDBC drivers (notably SQLite,
~13 MB) are bundled so the plugin works offline; only the driver of the configured
backend is loaded. Adventure and Gson are deliberately not bundled (a second copy
would break `Component` identity on Paper 26.x).

## Versioning

`gradle.properties` → `version` expands into `plugin.yml` (`${version}`) and
`velocity-plugin.json` (`${version}`). `verifyReleaseMetadata` enforces consistency
with `CHANGELOG.md`.

## Reproducible builds

- Gradle Wrapper is pinned with `distributionSha256Sum` and URL validation.
- Spotless enforces formatting; the shadow task uses reproducible timestamps/order.
- CI builds on GitHub-hosted runners only.
