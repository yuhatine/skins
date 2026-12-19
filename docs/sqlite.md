# SQLite

The default backend for standalone servers.

```yaml
database:
  type: sqlite
  sqlite:
    file: "data/yuhaskins.db"   # resolved inside plugins/YuhaSkins/
```

- No configuration beyond the file path; the driver is bundled.
- WAL journal mode and `busy_timeout=5000` are applied at startup and at migration.
- The file path is resolved inside `plugins/YuhaSkins/` and parent directories are
  created automatically.
- **Not usable for multi-server networks**: SQLite files cannot be shared across
  processes. Use [mysql.md](mysql.md) or [postgresql.md](postgresql.md) with Velocity.

## Verification

`SqliteRepositoryTest` runs the full repository contract against a real SQLite file
(migrations, selections, revisions, cross-instance serialisation, library
pagination/ownership, unavailable-path handling) on every build.
