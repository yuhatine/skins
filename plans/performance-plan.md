# Performance Plan — YuhaSkins

Design target: **idle cost ≈ 0** on both Paper and Velocity. No repeating tasks, no
polling, no packet listeners unless an operation needs them, no work on the server
thread beyond constructing/scheduling tasks and applying already-resolved data.

## 1. Threading model

| Work | Executor | Notes |
|---|---|---|
| Mojang HTTP (username → UUID, profile → textures) | `java.net.http.HttpClient` async + YuhaSkins HTTP executor (virtual threads or bounded pool) | `sendAsync`, never blocking |
| MineSkin HTTP | same | timeouts, single-flight per player |
| JDBC | dedicated bounded `ExecutorService` (size = pool max, queue bounded) | HikariCP underneath |
| Cache maintenance | Caffeine internal (no scheduled task) | TTL + size eviction lazily |
| Applying skin to a player (profile mutation, packets) | Paper: entity scheduler of that player (Folia-safe) | only after async resolution completes |
| GUI open/update | entity scheduler of the player | checks online + open menu identity |
| Velocity DB work | Velocity async scheduler | profile updates on the event thread only where API requires |

No YuhaSkins-owned repeating task exists. The only scheduled tasks are one-shot
deliveries back onto the right thread.

## 2. Caching

| Cache | Key | Value | TTL (default) | Max size |
|---|---|---|---|---|
| Mojang name → UUID | lowercase username | UUID + timestamp | 30 min (negative: 2 min) | 10,000 |
| Mojang profile textures | UUID | `SkinTexture` | 6 h | 10,000 |
| MineSkin URL results | normalized URL | `SkinTexture` | 24 h | 2,000 |
| Selected skin per player (session) | UUID | `(skin, revision)` | session / 30 min after quit | 5,000 |
| Library page | `(uuid, page, size)` | page snapshot | invalidated on write by that uuid | 500 |
| Bedrock conversion | Floodgate UUID + skin hash | `SkinTexture` | 24 h | 1,000 |

All caches are bounded and use time-based expiry; no unbounded maps. Single-flight
(`AsyncCache`/`CompletableFuture` map) coalesces concurrent requests for the same
key so a cache miss never stampedes (e.g. 30 players requesting "Notch" at once = 1
HTTP call). Cache hits/misses/evictions counters exposed via `/skin admin cache
status` (debug) and metrics in debug log only.

## 3. Network budget per operation

- Username skin change (cold): 2 Mojang calls (name→UUID, profile) + 0 MineSkin.
  Warm: 0–2 calls depending on cache TTL.
- URL skin change (cold): 1 MineSkin generate call. Warm: 0.
- Join with existing selection: 1 indexed DB SELECT (async), 0 HTTP calls, and 0
  packets if the selection matches what the proxy already sent (revision compare).
- Library open: 1 indexed DB SELECT for the page + 1 COUNT.

## 4. Packet discipline

- No always-on packet listeners. PacketEvents is initialised once; the only
  listener is registered transiently around a skin apply (or a single listener
  gated by an `AtomicBoolean` "apply in progress" so the callback is a single
  branch when idle) — see `plans/packet-design.md`.
- Packet callbacks only construct/send packets; zero I/O, zero DB, zero HTTP.
- Skin application deduplicated: if the resolved `texture_hash` equals the player's
  currently applied hash, no profile write and no packets are sent.

## 5. Startup and shutdown

- Startup: config load (< 10 ms), async DB connect + migration (does not delay
  enable beyond a short bounded wait if `startup-blocking-check` enabled — default
  async with lazy readiness), PacketEvents init (~100–300 ms), no network calls
  unless an admin command asks.
- Shutdown: stop accepting tasks, drain executor ≤ 3 s, close Hikari pool, close
  HTTP client, cancel listeners; no data loss for committed transactions.

## 6. Memory

- Texture payloads (~0.5–1 KiB each) stored once per unique hash in a weak/bounded
  cache; library pages hold references to the same `SkinTexture` instances.
- No per-player packet buffers, no per-tick allocations in hot paths.
- `SkinTexture` immutable records; item building uses cached `ItemStack` prototypes
  where safe (cloned per render).

## 7. Measurement plan (Stage 9)

- Unit-level micro benchmarks for validators/parsers (JMH optional, not mandatory).
- Paper test server: spark/timings snapshot idle vs. 10 concurrent skin changes;
  assert zero main-thread tasks > 5 ms attributable to YuhaSkins and zero
  YuhaSkins threads active when idle (thread dump check).
- Heap: run 500 simulated library entries + 1,000 cached profiles and verify
  bounded caches never exceed configured maximum (unit test on cache).
- Verify with `jcmd Thread.print` that no `ForkJoinPool.commonPool` blocking JDBC
  occurs and that HTTP threads are idle (parked) when no request is in flight.
- Results recorded in `docs/performance.md`.
