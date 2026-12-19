# Environment Audit — YuhaSkins

Date: 2026-12-19
Host: Ubuntu 24.04.3 LTS (x86_64, kernel 6.8), 4 vCPU, 3.8 GiB RAM, 11 GiB free on `/`.
Working directory: `/root/yuhaskins` (was empty at audit time).

## 1. Java

| Item | Result |
|---|---|
| `java` / `javac` | `/usr/bin/java` → OpenJDK 25.0.5.1 (2026-11-17), 64-Bit Server VM |
| Installed JDKs | `/usr/lib/jvm/java-25-openjdk-amd64`, `/usr/lib/jvm/java-1.25.0-openjdk-amd64` (only JDK 25) |
| JDK 21 | **Not installed** |
| `JAVA_HOME` | unset |
| SDKMAN | not installed |

Implication: the Paper 1.21.x artifact targets Java 21 bytecode. A JDK 21 toolchain
must be provisioned for that module. Two independent mechanisms were verified as
reachable:

- Gradle toolchain auto-provisioning through the Foojay Disco resolver
  (`https://api.foojay.io` → HTTP 200; Temurin 21 Linux x64 tarball listed).
- Adoptium API (`https://api.adoptium.net` → HTTP 200).

Decision: use Gradle Java toolchains with the Foojay resolver plugin in
`settings.gradle.kts`. Gradle downloads a JDK 21 into `~/.gradle/jdks` on demand;
no system package is modified. CI installs both JDK 21 and JDK 25 explicitly via
`actions/setup-java`.

## 2. Build tools

| Tool | Result |
|---|---|
| Gradle (system) | **Not installed** (`gradle: command not found`) |
| Cached Gradle distribution | `~/.gradle/wrapper/dists/gradle-9.8.2-bin` (pre-existing) |
| Maven | **Not installed** |
| Latest Gradle (services.gradle.org) | 9.9.4, released 2026-12-10, SHA-256 `b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b` |

Action taken: generated the Gradle Wrapper with the cached Gradle 9.8.2 launcher:

- `gradle/wrapper/gradle-wrapper.properties` → Gradle 9.9.4, `-bin` distribution,
  `distributionSha256Sum` pinned, `validateDistributionUrl=true`.
- `gradlew` / `gradlew.bat` / `gradle/wrapper/gradle-wrapper.jar` committed.
- `./gradlew --version` verified: **Gradle 9.9.4**, Kotlin 2.4.21, daemon on JDK 25.0.5.1.
- Wrapper JAR SHA-256 compared against `gradle-9.9.4-wrapper.jar.sha256` from
  services.gradle.org: **match**.

Decision: use Gradle Wrapper exclusively (Kotlin DSL) for local builds and CI.
Nothing is installed or upgraded on the host.

## 3. Git and GitHub

| Item | Result |
|---|---|
| `git` | 2.43.0 |
| `user.name` / `user.email` | `yuhatine` / `tinefathur@gmail.com` |
| `credential.helper` | `!/usr/bin/gh auth git-credential` |
| `gh` | 2.45.0 |
| `gh auth status` | logged in as `yuhatine`; token scopes: `admin:org`, `delete_repo`, `gist`, `repo`, `user`, `workflow`, `write:packages` |
| Existing remote repo `yuhatine/skins` | **Did not exist** — `gh repo view` and `api.github.com/repos/yuhatine/skins` both returned 404 |
| Action | Created public repository `https://github.com/yuhatine/skins` (empty, no initial commit, no license file added by GitHub) |
| Local repo | `git init -b master` in `/root/yuhaskins`; remote `origin` = `https://github.com/yuhatine/skins` |

The repository was created empty so that the first push establishes `master` as the
default branch with a clean history owned by this project. No existing repository,
branch, or tag was overwritten.

## 4. Network reachability (HTTP status, GET, 15 s timeout)

| Endpoint | Status | Used for |
|---|---|---|
| `https://repo1.maven.org/maven2/` | 200 | Maven Central (Adventure, HikariCP, SQLite JDBC, JUnit, etc.) |
| `https://services.gradle.org/distributions/` | 200 | Gradle Wrapper distribution |
| `https://repo.papermc.io/repository/maven-public/` | 200 | `paper-api`, `velocity-api` |
| `https://repo.papermc.io/repository/maven-snapshots/` | 200 | Paper snapshots |
| `https://fill.papermc.io/v3/projects/paper` | 200 | Paper build metadata (v3 Fill API; **v2 api.papermc.io is sunset → HTTP 410**) |
| `https://repo.codemc.io/repository/maven-releases/` (PacketEvents) | 200 | `com.github.retrooper.packetevents:*:2.3.0` |
| `https://repo.extendedclip.com/releases/` | 200 | PlaceholderAPI `2.12.3` |
| `https://repo.opencollab.dev/main/` | 200 | Floodgate API / Geyser API (version metadata retrieved) |
| `https://jitpack.io/` | 200 | fallback only |
| `https://hub.spigotmc.org/nexus/content/repositories/snapshots/` | 200 | not planned as a dependency |
| `https://api.mojang.com/` | 404 (root) — API paths are separate | Profile lookups |
| `https://api.mineskin.org/` | 200 | MineSkin generation |
| `https://api.foojay.io` / `https://api.adoptium.net` | 200 | JDK 21 toolchain provisioning |
| `https://api.github.com/` | 200, rate limit 5000/h, remaining 5000 | CI / release automation |

## 5. Verified current artifact versions (as of 2026-12-19)

| Artifact | Latest observed | Source |
|---|---|---|
| Paper builds | `26.4.1` build 75 (ALPHA, 2026-12-19); 26.3, 26.2, 26.1.2, 1.21.11, 1.21.10, 1.21.9, 1.21.8, 1.21.7, 1.21.6, … 1.21 | fill.papermc.io v3 |
| `io.papermc.paper:paper-api` | `1.21.11-R0.1-SNAPSHOT` line and `26.4.1.build.75-alpha` line | repo.papermc.io metadata |
| `com.velocitypowered:velocity-api` | `4.4.1` (release) | repo.papermc.io metadata |
| `com.github.retrooper.packetevents:*` | `2.3.0` | repo.codemc.io metadata |
| `me.clip:placeholderapi` | `2.12.3` | repo.extendedclip.com metadata |
| Floodgate API | `2.2.5-SNAPSHOT` line (see research.md for release picks) | repo.opencollab.dev metadata |
| Geyser API | `2.12.2-SNAPSHOT` line (see research.md for release picks) | repo.opencollab.dev metadata |
| Gradle | 9.9.4 | services.gradle.org |

## 6. Container / VM capability

- No `docker`, no `qemu-system-x86_64`, no nested virtualization assumed.
- Memory is 3.8 GiB total: running a Paper server plus a Velocity proxy plus a
  Geyser/Floodgate instance plus Gradle simultaneously is tight but feasible for
  single-server smoke tests if JVMs are capped (`-Xmx512M`–`768M`).
- Full multi-server network tests (Velocity + 2 Paper + Geyser/Floodgate + MySQL +
  PostgreSQL) cannot be run reliably in this 4 GiB sandbox. They are designed for
  GitHub-hosted runners via service containers / compose and are explicitly marked
  as environment-dependent in `plans/testing-plan.md`.

## 7. Conclusions

1. Gradle Wrapper 9.9.4 is the single build entry point; host tooling is untouched.
2. Java 25 runs Gradle; Java 21 is obtained as a Gradle toolchain for 1.21.x
   artifacts. Nothing is compiled for Java 25 except the module that must be.
3. GitHub auth has `repo` + `workflow` scopes, sufficient to push branches and
   create releases; CI workflows will run on GitHub-hosted runners.
4. All required Maven repositories and both external HTTP APIs (Mojang, MineSkin)
   are reachable from this host, so real network integration tests are possible
   during development (kept out of unit tests and rate-limit friendly).
5. The GitHub repository now exists and is empty; the branching topology is
   described in `plans/git-branching-strategy.md` and awaits approval before any
   `velo` / version branch is created.
