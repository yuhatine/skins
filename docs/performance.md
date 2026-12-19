# Performance

Design targets: **no repeating tasks**, **no polling**, **no packet listeners while
idle**, and no blocking work on the server thread.

## Threading

| Work | Executor |
|---|---|
| Mojang / MineSkin HTTP | JDK async `HttpClient` (non-blocking) |
| JDBC | dedicated pool `YuhaSkins-Storage` (bounded queue) |
| Player work (profile, GUI) | entity scheduler (`player.getScheduler()` on Folia, main thread on Paper) |
| Global work | `GlobalRegionScheduler` on Folia / scheduler on Paper |
| Caches | lazy TTL/LRU eviction, no maintenance task |

## Caches (`cache.yml`)

| Cache | Default TTL | Default max |
|---|---|---|
| name → UUID, profile textures | 360 min | 10 000 each |
| URL → MineSkin texture | 1440 min | 2 000 |
| selection per session | 30 min | 5 000 |
| negative results | 2 min | shared bound |

All caches are bounded and single-flight: concurrent requests for the same key share
one loader future.

## Network budget (cold / warm)

- Username change: 2 Mojang calls cold, 0 warm.
- URL change: 1 MineSkin job (queue + polls) cold, 0 warm.
- Join with selection: 1 indexed SELECT + 0–1 HTTP only when applying; no packets
  when unchanged.
- Library open: 1 COUNT + 1 page SELECT.

## Idle cost

- No repeating tasks (verified by design: the scheduler wrapper exposes `repeating`
  but nothing in the plugin calls it).
- PacketEvents listener is registered only during a pending refresh window and
  unregistered when empty (`PacketEventsBridge.pendingCount()` / `isListenerRegistered()`).
- HTTP threads are JDK client threads parked when idle; the storage pool threads are
  idle without connection load.

## Measured evidence (development sandbox)

- Startup to enable on Paper 1.21.11: < 1 s after server start (`Storage ready` log).
- `/skin admin database status`: SQLite latency 3 ms (1.21.11) / 5 ms (26.4.1).
- 16/16 live API driver checks (Mojang lookups + SQLite writes) completed in ~2 s.

Not yet measured: long-running heap profiling and Folia region timing — planned in
`plans/performance-plan.md` Stage 9.
