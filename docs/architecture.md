# Architecture

See `plans/architecture.md` for the full design and rejected alternatives. Summary:

```
api   (public interfaces + records, no dependencies)
  ▲
common  (validators, texture parser, caches, HTTP clients, SkinService, text renderer, config)
  ▲                ▲
storage          platform:paper (master)      platform:velocity (velo)
(HikariCP JDBC)   GUI/input/commands/hooks     login profile, sync relay, commands
```

- **Platform API first**: Paper `PlayerProfile` API applies skins; PacketEvents only
  verifies/corrects refresh.
- **Async everywhere**: `java.net.http.HttpClient` for HTTP, a dedicated bounded pool
  for JDBC, entity/global/async schedulers for anything touching players.
- **One truth**: shared database + per-player `revision`; join-sync applies newer
  revisions; `yuhaskins:sync` plugin messages are an optimisation relayed by Velocity.
- **Content-addressed textures**: one payload per unique signed texture.
- **Bounded everything**: caches, queues, retries, log output.
- **Isolation**: the Paper jar and Velocity jar never contain each other's classes
  (checked by the release workflow).
- **No extra modules** for integrations/databases: they are contained packages inside
  the platform modules with compile-only APIs and lazy driver loading.

## Branch layout

- `master` — Paper platform + shared modules (authoritative for shared code).
- `velo` — branches from `master`, adds `platform/velocity`; shared changes are
  synced selectively.
- Version branches (`1.0.0`, …) — merge of `master` + `velo` at release time; tags
  `v<version>` are created by the release workflow.

See `plans/git-branching-strategy.md`.
