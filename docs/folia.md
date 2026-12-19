# Folia Support

YuhaSkins targets Folia 1.21–26.3 with the `YuhaSkins-Paper` artifact.

## What makes it Folia-safe

- `plugin.yml` declares `folia-supported: true` (required by Folia to even load the
  plugin).
- All player-bound work (profile mutation, GUI open/update, input callbacks) runs on
  the **entity scheduler** (`Player#getScheduler()`), never on a global "main thread".
- Global work uses `GlobalRegionScheduler`, async work uses `AsyncScheduler` plus a
  dedicated bounded pool for JDBC/HTTP.
- Folia is detected at runtime with `ServerBuildInfo.isBrandCompatible(Key("papermc",
  "folia"))` (with a `RegionizedServer` class probe as a fallback for very old Paper).
  On regular Paper the same schedulers exist and behave like Bukkit's, so one code path
  serves both.
- Database work is inherently thread-safe (dedicated pool), and network callbacks
  return to the entity scheduler before touching a player.

## Verification status

The smoke harness supports Folia (`scripts/smoke/run-folia.sh`, Fill API project
`folia`) and the `compatibility.yml` workflow tests Folia 1.21.11 and 26.3 when
dispatched. Folia has **not been run in the development sandbox** (no Docker/network
isolation for Folia's region model); Folia support is therefore "implemented, smoke
pending" until that CI job passes — see `plans/testing-plan.md`.
