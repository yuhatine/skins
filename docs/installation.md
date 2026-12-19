# Installation

## Requirements

| Platform | Version | Java | Artifact |
|---|---|---|---|
| Paper | 1.21.x – 26.x (tested 1.21.6, 1.21.11, 26.4.1) | 21 for 1.21.x, 25 for 26.x | `YuhaSkins-Paper-<version>.jar` |
| Folia | 1.21 – 26.3 | same as Paper | `YuhaSkins-Paper-<version>.jar` |
| Velocity | 4.4.x | 25 | `YuhaSkins-Velocity-<version>.jar` |

Download artifacts from the [Releases](https://github.com/yuhatine/skins/releases) page.
Verify `SHA256SUMS` after downloading.

## Standalone Paper / Folia

1. Stop the server.
2. Copy `YuhaSkins-Paper-<version>.jar` into `plugins/`.
3. Start the server. YuhaSkins creates `plugins/YuhaSkins/` with:
   `config.yml`, `database.yml`, `cache.yml`, `gui.yml`, `integrations.yml`,
   `permissions.yml`, `i18n/en_US.yml`, `i18n/id_ID.yml`.
4. Run `/skin` in game (permission `yuhaskins.use`, default: everyone).

Default storage is SQLite at `plugins/YuhaSkins/data/yuhaskins.db`. No extra software
is required: the database pool (HikariCP) and the SQLite/MySQL/PostgreSQL drivers are
bundled in the jar, and only the driver of the configured backend is loaded.

Optional soft dependencies (install only if you use them):
- **PlaceholderAPI** — `%yuhaskins_*%` placeholders.
- **Floodgate** / **Geyser** — Bedrock player skin handling (see [bedrock-integration.md](bedrock-integration.md)).
- **PacketEvents plugin** — not required; PacketEvents 2.15.1 is bundled inside YuhaSkins.

## Velocity network

Each component gets its own jar — never put the Velocity jar on a backend or the
Paper jar on the proxy.

| Where | File | Notes |
|---|---|---|
| Velocity proxy `plugins/` | `YuhaSkins-Velocity-<version>.jar` | creates `plugins/yuhaskins/config.yml` |
| Every Paper backend `plugins/` | `YuhaSkins-Paper-<version>.jar` | normal Paper installation |

All components must point at the **same MySQL or PostgreSQL database** and use the
same `table-prefix`. SQLite cannot be shared between processes.

See [velocity.md](velocity.md) for the full network procedure (forwarding mode,
shared database, verification steps), [mysql.md](mysql.md), [postgresql.md](postgresql.md).

## Updating

Replace the jar(s) and restart. Schema migrations run automatically on startup
(`database.migration.auto: true`). Starting an older YuhaSkins against a newer schema
logs a warning instead of writing incompatible data.

## Uninstalling

Remove the jar(s). Your data stays in `plugins/YuhaSkins/` (and in the external
database when configured); delete it manually if it is no longer needed.
