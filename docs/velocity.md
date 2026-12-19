# Velocity Network Setup

The Velocity module is a **separate artifact** (`YuhaSkins-Velocity-<version>.jar`,
targeting Velocity 4.4.x / Java 25). The Paper artifact is not loaded on the proxy
and vice versa.

## Topology

```
                     Velocity (4.4.x)
                    YuhaSkins-Velocity.jar
                            │
          ┌─────────────────┴─────────────────┐
      lobby: Paper 1.21+              survival: Paper 1.21+
      YuhaSkins-Paper.jar             YuhaSkins-Paper.jar
                            │
                 ┌──────────┴──────────┐
              MySQL / PostgreSQL (shared, same table-prefix)
```

## Install steps

1. **Database first**: create MySQL/PostgreSQL and configure it in the proxy config
   *and* in each backend's `database.yml` (same host, database, user, `table-prefix`).
2. Proxy: drop `YuhaSkins-Velocity-<version>.jar` into `plugins/`. On first start it
   creates `plugins/yuhaskins/config.yml`; edit `database.*`, save, restart.
3. Backends: install `YuhaSkins-Paper-<version>.jar` in each server's `plugins/` and
   point `database.yml` at the same database.
4. Recommended Velocity `velocity.toml`:
   ```toml
   player-info-forwarding-mode = "modern"   # forwards UUID, IP and skins
   forwarding.secret-file = "forwarding.secret"
   ```
   Backends must have `proxies.velocity.enabled=true` and the same
   `proxies.velocity.secret` in `paper-global.yml`.
5. Start the proxy: it logs `storage ready (...)` and accepts `/yuhaskins status`.

## What runs where

| Responsibility | Proxy | Backend |
|---|---|---|
| Read selection and inject it into the login profile (`GameProfileRequestEvent`) | yes | no (its join-sync applies the selection if the proxy missed it) |
| Publish `yuhaskins:sync` after a change | no | yes |
| Relay `yuhaskins:sync` between backends | yes | no |
| GUI, commands, library, MineSkin/Mojang calls | no | yes |
| Shared database (source of truth) | yes | yes |

## Login behaviour

`apply-on-login.enabled: true` reads the selection asynchronously during
`GameProfileRequestEvent` with a `timeout-millis` budget (default 1500 ms). On
timeout or failure the player logs in with the vanilla profile and the backend
join-sync applies the skin on join — login is never delayed by a slow database.

## Verification status

- Headless smoke: **passed on Velocity 4.4.1** (plugin loads, storage ready, `/yuhaskins
  status` reports `available: true`).
- CI builds the Velocity module on JDK 25 on the `velo` branch and on version
  branches (verified green on 2026-12-19), and the release workflow builds, checks
  and smoke-tests both artifacts before publishing.
- Multi-backend network test (Velocity + two Paper backends + MySQL, real player
  switching): **not automated yet**. Shared-database revision semantics are covered
  by the MySQL/PostgreSQL repository contract tests (passed in CI), but a full
  two-backend network run with real clients is still a manual/planned verification
  item — do not treat it as verified.
