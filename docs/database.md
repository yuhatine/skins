# Database

YuhaSkins persists selections and libraries in one of three backends:

| Backend | Default | Multi-server (Velocity) | Notes |
|---|---|---|---|
| SQLite | yes | **not supported** (one process per file) | bundled driver, zero configuration |
| MySQL | no | yes | recommended default for networks |
| PostgreSQL | no | yes | recommended default for networks |

Configuration lives in `database.yml` (see [configuration.md](configuration.md)).
Passwords may use `${ENV_VAR}` substitution and are never logged.

## Schema (v1)

```
ys_schema_version  (version, description, installed_at)
ys_skin_textures   (id, texture_value, texture_signature, texture_hash UNIQUE,
                    model, texture_url, created_at)
ys_skins           (id, texture_id FK, name, owner_uuid, owner_name, source_type,
                    source_value, created_at)
ys_players         (uuid PK, username, selected_skin_id FK NULL, revision, updated_at)
ys_library         (id, player_uuid, skin_id FK, display_name, visibility,
                    created_at, UNIQUE(player_uuid, display_name))
```

- Texture payloads are **content-addressed** by SHA-256 over value+signature, so a
  texture selected by many players is stored once.
- `ys_players.revision` increments in the same transaction as every selection change.
- `selected_skin_id` uses `ON DELETE SET NULL`, so deleting a skin never breaks a
  player row.

## Access rules

- HikariCP pool (`database.pool.*`), prepared statements only, dialect-specific DDL
  (`SqlDialect`) for SQLite/MySQL/PostgreSQL.
- Only the configured backend's JDBC driver class is loaded (lazy `driverClassName`).
- All queries and writes run on a dedicated bounded pool (`YuhaSkins-Storage`),
  never on the server thread or the common fork-join pool.
- Failures are reported as typed `SkinApiException(STORAGE_UNAVAILABLE)`; the plugin
  stays enabled and reports `storage unavailable` on `/skin admin database status`.

## Cross-server synchronisation

Shared database is the **single source of truth**; there is no polling and no Redis.

1. Every selection change increments `ys_players.revision` inside the transaction.
2. When a player joins any backend, YuhaSkins reads their row asynchronously and
   applies it only when `db.revision > applied.revision` in this session (join-sync).
3. After a successful change the backend publishes `yuhaskins:sync` (payload
   `version, revision, uuid`) so the Velocity module relays it to other backends in
   the same session — an **optimisation**; if the message never arrives (proxy absent,
   restart, packet loss), the next join still applies the correct skin.
4. Incoming messages are only trusted when the payload UUID equals the sending
   player's UUID (or the message came from a server connection and the player is
   online), so a client can at most trigger a redundant read of its own selection.

## Migrations

- Versioned migration steps are applied at startup inside a transaction where the
  backend supports transactional DDL (SQLite/PostgreSQL); MySQL records each step
  after it succeeds.
- `ys_schema_version` records the applied version; starting an older YuhaSkins
  against a newer schema logs an error and disables storage features rather than
  writing incompatible data.
- `database.migration.auto: false` skips automatic migrations (advanced users).

## Pool defaults

| Key | Default |
|---|---|
| `pool.maximum-pool-size` | 8 (4 on Velocity) |
| `pool.minimum-idle` | 2 (1 on Velocity) |
| `pool.connection-timeout-ms` | 5000 (3000 on Velocity) |
| `pool.idle-timeout-ms` | 600000 |
| `pool.max-lifetime-ms` | 1800000 |

SQLite additionally uses WAL mode and `busy_timeout=5000`.

See also: [sqlite.md](sqlite.md), [mysql.md](mysql.md), [postgresql.md](postgresql.md).
