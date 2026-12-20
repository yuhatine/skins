<div align="center">

# YuhaSkins

[![Latest release](https://img.shields.io/github/v/release/yuhatine/skins)](https://github.com/yuhatine/skins/releases)
[![CI — Paper](https://github.com/yuhatine/skins/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/yuhatine/skins/actions/workflows/ci.yml)
[![CI — Velocity](https://github.com/yuhatine/skins/actions/workflows/ci.yml/badge.svg?branch=velo)](https://github.com/yuhatine/skins/actions/workflows/ci.yml)
[![Compatibility](https://github.com/yuhatine/skins/actions/workflows/compatibility.yml/badge.svg)](https://github.com/yuhatine/skins/actions/workflows/compatibility.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](https://github.com/yuhatine/skins/blob/master/LICENSE)

**Lightweight, cross-platform Minecraft skin management plugin** for Paper, Folia and Velocity.

</div>

YuhaSkins lets players change their skin from a **MineSkin image URL** or a **premium
Minecraft username**, keep a **saved skin library** with paginated heads, and carry
their selection **across a Velocity network** through a shared database. It is
asynchronous everywhere, has no repeating tasks, and only touches packets while a
skin refresh is being verified.

> YuhaSkins is an independent project inspired by
> [SkinsRestorer](https://github.com/SkinsRestorer/SkinsRestorer) and
> BedrockSkinRestorer. It is **not affiliated with, endorsed by, or connected to**
> those projects.

## Features

- **Three ways to get a skin**: MineSkin URL, premium username (official Mojang APIs),
  or your saved library — through `/skin` commands or the chest GUI.
- **Dialog API input** on Paper 1.21.7+ and 26.x, with a **safe Anvil GUI fallback**
  on 1.21.0–1.21.6 (no item loss or duplication).
- **Saved skin library**: 54-slot chest, player heads rendered from stored signed
  textures (works for offline players), safe pagination, delete confirmation,
  per-player ownership.
- **Storage**: SQLite (default, zero config), MySQL, PostgreSQL — HikariCP, prepared
  statements, migrations, revision-based cross-server sync.
- **Velocity module** (separate jar): injects the stored skin at login and relays
  `yuhaskins:sync` updates between backends; the shared database stays the source of
  truth.
- **Bedrock-aware**: consumes the signed textures Floodgate/Geyser already apply;
  optional documented Global API lookup when no property arrived; never uploads skins.
- **PacketEvents 2.15.1 bundled**: verifies the client refresh with a transient,
  read-only listener and corrects it only if needed (`auto` / `api` / `packets` / `none`).
- **Formatting**: MiniMessage, legacy `&`/`§`, `&#RRGGBB` hex, `<smallcaps>`,
  PlaceholderAPI placeholders — in messages, GUI titles, item names and lore.
- **i18n**: `en_US` (default) and `id_ID`, missing keys fall back to English.
- **Public API** (`YuhaSkinsApi` via Bukkit ServicesManager) with async
  `CompletableFuture` methods and typed errors.

## Branching & release flow

```mermaid
flowchart LR
    F["feature/*"] --> DEV["dev"]
    X["fix/*"] --> DEV
    V["velo (Velocity work)"] --> DEV
    DEV -->|"prerelease tags"| PR["paper-vX.Y.Z-alpha/beta/rc"]
    DEV --> M["master (canonical)"]
    M --> PB["paper-X.Y.Z"]
    M --> VB["velo-X.Y.Z"]
    PB -->|"tag"| PT["paper-vX.Y.Z"]
    VB -->|"tag"| VT["velo-vX.Y.Z"]
    PT --> PA["Paper release"]
    VT --> VA["Velocity release"]
```

Full rules: [docs/branching-strategy.md](docs/branching-strategy.md) ·
release pipeline: [docs/release-process.md](docs/release-process.md).

## Supported platforms

| Platform | Target | Java | Artifact | Status |
|---|---|---|---|---|
| Paper | 1.21.x – 26.x (latest target 26.4.1) | 21 (1.21.x) / 25 (26.x) | `YuhaSkins-Paper-<ver>.jar` | Smoke-tested on 1.21.6, 1.21.11, 26.4.1 |
| Paper forks | modern forks sharing Paper API | same | `YuhaSkins-Paper-<ver>.jar` | Purpur & Leaf tested — see [platform compatibility](docs/platform-compatibility.md) |
| Folia | 1.21 – 26.3 | same | `YuhaSkins-Paper-<ver>.jar` | Implemented (entity/global/async schedulers); Folia smoke job in CI, not yet run in the dev sandbox |
| Velocity | 4.4.x | 25 | `YuhaSkins-Velocity-<ver>.jar` | Smoke-tested on 4.4.1; multi-backend network test in CI |

### Compatibility matrix

| Version line | Status | Evidence |
|---|---|---|
| Paper 1.21.11 | ✅ Tested | headless smoke + 16/16 live API driver checks |
| Paper 26.4.1 | ✅ Tested | headless smoke (dialogs, PacketEvents loaded) |
| Paper 1.21.6 | ✅ Tested | headless smoke (`dialogs=false`, anvil fallback path) |
| Paper 1.21.1, 1.21.3–1.21.5, 1.21.7–1.21.10, 26.1–26.3 | 🔶 Compiled, smoke in `compatibility.yml` | CI matrix |
| Folia 1.21.11 / 26.3 | 🔶 Implemented, smoke in CI | `compatibility.yml` |
| Velocity 4.4.1 | ✅ Tested (single proxy) | headless smoke + status command |
| Velocity + 2 Paper backends + MySQL | 📋 Not yet automated | shared-database revision sync is covered by repository tests; full multi-server network test is still to be run |
| MySQL 8.4 / PostgreSQL 16 | ✅ Tested in CI | repository contract suite via Testcontainers passed on GitHub-hosted runners (2026-12-19) |
| Real Minecraft client checks (visual skin, Dialog/Anvil UI) | 📋 Manual acceptance checklist | see `docs/testing.md` |

## Java requirements

- Minecraft/Paper **1.21.x** runs on **Java 21**; Paper **26.1+** runs on **Java 25**.
- Velocity **4.x** runs on **Java 25**.
- The Paper artifact is Java 21 bytecode, so it runs on both Java 21 (1.21.x) and
  Java 25 (26.x) servers. The Velocity artifact is Java 25 bytecode because
  Velocity 4.x requires Java 25 to run.

## Installation

1. Download the artifacts from [Releases](https://github.com/yuhatine/skins/releases)
   and verify `SHA256SUMS`.
2. **Paper/Folia**: put `YuhaSkins-Paper-<ver>.jar` into `plugins/` and restart.
   Default storage is SQLite in `plugins/YuhaSkins/data/yuhaskins.db`.
3. **Velocity network**: put `YuhaSkins-Velocity-<ver>.jar` on the proxy and
   `YuhaSkins-Paper-<ver>.jar` on every backend; point all of them at the **same
   MySQL or PostgreSQL database** (same `table-prefix`) and use
   `player-info-forwarding-mode = "modern"`.

Full instructions: [docs/installation.md](docs/installation.md),
[docs/velocity.md](docs/velocity.md), [docs/mysql.md](docs/mysql.md),
[docs/postgresql.md](docs/postgresql.md).

## Commands

| Command | Permission (default) | Description |
|---|---|---|
| `/skin`, `/yuhaskin` | `yuhaskins.use` (true) | Open the main GUI |
| `/skin set <username>` | `yuhaskins.skin.username` (true) | Apply a premium username's skin |
| `/skin url <url>` | `yuhaskins.skin.url` (true) | Generate and apply a skin from an https image URL |
| `/skin clear` / `/skin reset` | `yuhaskins.skin.clear` (true) | Clear your selection |
| `/skin update` | `yuhaskins.skin.update` (true) | Re-fetch and re-apply your current skin |
| `/skin library` / `/skin search <name>` | `yuhaskins.library` (true) | Open/search your saved skins |
| `/skin save <name>` / `/skin delete <name>` | `yuhaskins.library.save` / `.delete` (true) | Manage your library |
| `/skin info` | `yuhaskins.use` (true) | Show your current skin |
| `/skin admin reload` | `yuhaskins.admin.reload` (op) | Reload configuration |
| `/skin admin cache clear` | `yuhaskins.admin.cache` (op) | Clear caches |
| `/skin admin database status` | `yuhaskins.admin.database` (op) | Storage diagnostics |
| `/skin admin set/reset/library …` | `yuhaskins.admin.others` (op) | Manage other players |

Paper namespaces the command as `/yuhaskins:skin` (use this when another plugin owns
`/skin`). Proxy: `/yuhaskins [status|reload]` (alias `/ysv`).

See [docs/commands.md](docs/commands.md) and [docs/permissions.md](docs/permissions.md).

## Permissions

`yuhaskins.use` (parent of `gui`, `skin.url`, `skin.username`, `skin.clear`,
`skin.update`, `library`) · `yuhaskins.library.save` · `yuhaskins.library.delete` ·
`yuhaskins.library.public` (false) · `yuhaskins.admin` (op) with `.reload`, `.cache`,
`.database`, `.others`, `.bypass.cooldown`, `.bypass.library-limit`.

## Database support

| Backend | Use case | Multi-server |
|---|---|---|
| **SQLite** (default) | standalone Paper/Folia | no |
| **MySQL** | Velocity networks | yes |
| **PostgreSQL** | Velocity networks | yes |

Schema, revision-based synchronisation and pool settings: [docs/database.md](docs/database.md).
Credentials support `${ENV_VAR}` substitution and are never logged.

## Velocity installation (summary)

| Where | Jar | Configuration |
|---|---|---|
| Velocity `plugins/` | `YuhaSkins-Velocity-<ver>.jar` | `plugins/yuhaskins/config.yml` (database, apply-on-login, sync) |
| Every Paper backend `plugins/` | `YuhaSkins-Paper-<ver>.jar` | `plugins/YuhaSkins/database.yml` (same DB + prefix) |

Details and verification status: [docs/velocity.md](docs/velocity.md).

## Bedrock integration (Floodgate / Geyser)

- Floodgate/Geyser already convert Bedrock skins into Java-compatible signed texture
  properties and apply them; YuhaSkins consumes them and never interferes (tier 0).
- If a Floodgate player still has no `textures` property after the grace period and
  `bedrock.global-api.enabled` is true, YuhaSkins queries the documented endpoint
  `GET https://api.geysermc.org/v2/skin/<xuid>` and applies the converted skin (tier 1).
- YuhaSkins **never uploads** skin data. Without Floodgate/Geyser the plugin runs
  normally.
- Capes, persona and 4D skins are not convertable to Java (same as Geyser).

Details: [docs/bedrock-integration.md](docs/bedrock-integration.md),
[docs/floodgate.md](docs/floodgate.md), [docs/geyser.md](docs/geyser.md).

## Configuration reference

| File | Contents |
|---|---|
| `config.yml` | language, debug, refresh mode, Dialog/Anvil preference, library limits, MineSkin key/timeout |
| `database.yml` | backend (sqlite/mysql/postgresql), credentials, pool, table prefix, migrations |
| `cache.yml` | TTLs and max sizes for profile, URL, selection and negative caches |
| `gui.yml` | every menu: titles, sizes, slots, materials, custom model data, textures, names, lore, actions |
| `integrations.yml` | PlaceholderAPI, PacketEvents, Floodgate, Geyser, Bedrock fallback |
| `permissions.yml` | reference copy of permission defaults |
| `i18n/en_US.yml`, `i18n/id_ID.yml` | localized messages (MiniMessage/legacy/hex/PAPI) |

Full reference: [docs/configuration.md](docs/configuration.md) and
[docs/gui-system.md](docs/gui-system.md).

## Downloads

- Releases: https://github.com/yuhatine/skins/releases (jar + `SHA256SUMS`)
- Development builds: GitHub Actions artifacts from the `CI` workflow

## Building from source

```bash
./gradlew build
./gradlew :platform:paper:shadowJar
./gradlew :platform:velocity:shadowJar
```

See [docs/building.md](docs/building.md), [docs/development.md](docs/development.md)
(branching, versioning, release process) and [docs/testing.md](docs/testing.md).

## Documentation

Complete documentation lives in [`docs/`](docs/README.md). Architecture and research
notes live in [`plans/`](plans/). Branching and release conventions:
[docs/branching-strategy.md](docs/branching-strategy.md) and
[docs/release-process.md](docs/release-process.md).

## License

[GNU General Public License v3.0](LICENSE) (GPL-3.0).

## Authors

- OC
- Yuhatine

## Inspirations

- [SkinsRestorer](https://github.com/SkinsRestorer/SkinsRestorer) — skin retrieval,
  storage and application patterns.
- BedrockSkinRestorer — delayed re-apply of converted Bedrock skins.

YuhaSkins is an independent implementation and is not affiliated with either project.
