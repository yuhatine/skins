# Architecture — YuhaSkins

Version: 1.0 (planning). This is the blueprint the implementation follows; deviations
require updating this file and the related plan.

## 1. Design principles

1. **Platform API first**: use Paper/Velocity APIs wherever they are safe and
   version-stable. PacketEvents is used only where packet-level work is required
   (see packet-design.md).
2. **Async by default**: HTTP and JDBC never run on the server thread; results are
   delivered back on the entity/global scheduler.
3. **One truth**: the shared database is authoritative for selections; in-memory
   caches are revision-aware and never override newer DB state.
4. **Bounded everything**: caches, queues, retries, log output.
5. **Minimal modules**: no module exists that does not earn its keep. Integration
   code (PacketEvents, Floodgate, Geyser, PAPI) lives inside the platform modules
   as isolated hook packages, not as separate Gradle modules, because their
   lifecycle is fully contained in the platform plugin.

## 2. Module graph (multi-branch: see git-branching-strategy.md)

```text
                        ┌────────────┐
                        │     api    │   public interfaces + events (no impl deps)
                        └─────┬──────┘
                              │
                        ┌─────▼──────┐
                        │   common   │   services, model, cache, config, i18n, text
                        └──┬──────┬──┘
                           │      │
                   ┌───────▼┐  ┌──▼────────┐
                   │ storage│  │ (paper)   │
                   └────┬───┘  │ platform  │
                        │      └───────────┘
                        │
                 ┌──────▼──────────────┐
                 │ platform:paper      │  (Paper 1.21.x–26.x, Folia; plugin.yml,
                 │                     │   GUI, input, commands, hooks: packetevents,
                 │                     │   floodgate, geyser, papi, storage wiring)
                 └─────────────────────┘

                 ┌──────────────────────┐
                 │ platform:velocity    │  (Velocity 4.4.x; velocity-plugin.json,
                 │                     │   login profile, commands, storage wiring,
                 │                     │   yuhaskins:sync relay)
                 └──────────────────────┘
```

Gradle layout (adjusted from the spec structure to avoid pointless fragmentation;
the spec's `integrations/*` and `storage/{sqlite,mysql,postgresql}` modules are
merged as described in §3):

```text
yuhaskins/
├── api/                       cv.yuhatine.skins.api
├── common/                    cv.yuhatine.skins.common
├── storage/                   cv.yuhatine.skins.storage
├── platform/
│   ├── paper/                 cv.yuhatine.skins.paper
│   └── velocity/              cv.yuhatine.skins.velocity      (on branch velo)
├── build-logic/               convention plugins (build-logic/)
├── test-driver/               CI-only smoke driver (not shipped)
├── docs/  plans/  scripts/  .github/workflows/
├── build.gradle.kts  settings.gradle.kts  gradle/libs.versions.toml
```

## 3. Why no separate `integrations/` or per-DB modules

- **Floodgate/Geyser/PAPI** are optional hooks invoked from exactly two places in
  the platform plugins (enable-time wiring, and the player-join/lookup path). They
  have no independent lifecycle or consumer, so a separate module would only add
  build complexity; the isolation requirement is met by a dedicated package with
  compileOnly API deps and no compile-time leakage (the classes are loaded via a
  `HookManager` only when the hook plugin is present).
- **SQLite/MySQL/PostgreSQL** share one repository implementation with a
  `SqlDialect`; three modules would triple-test the same code. Drivers are loaded
  lazily so only the configured backend is initialised.
- **PacketEvents** has to be *initialised* by YuhaSkins, which makes it part of the
  platform plugin's startup, not a separate deployment unit.

## 4. Key runtime flows

### 4.1 Skin change by username (self-service)

```text
input (dialog/anvil/command) → InputHandler.validate(username)
  → SkinSelectionService.requestChange(actor, UsernameSource(name))   [coalesced per player]
       ├─ ProfileCache.get(name)            → miss → MojangClient.nameToUuid()  [async HTTP]
       │                                       → ProfileCache.put (TTL 30 min, negative 2 min)
       └─ ProfileCache.get(uuid)            → miss → MojangClient.textures(uuid, unsigned=false)
                                                 validate → SkinTexture(value, signature, hash)
  → SkinRepository.upsertSkin(...)          [async JDBC; dedupe by texture_hash]
  → SkinRepository.select(uuid, skinId)     [async JDBC; revision++ transaction]
  → entity scheduler(player): SkinApplier.apply(profile property)  [Paper API]
  → publish yuhaskins:sync (uuid, revision) [plugin message, fire-and-forget]
  → message skin-applied (or typed error)   [entity scheduler]
```

### 4.2 Skin change by URL

```text
input → SkinUrlValidator.validate(raw)        [https, host allowlist, SSRF rules]
  → MineSkinCache.get(normalizedUrl)          → miss → MineSkinClient.generate(url, variant)   [async]
       rate-limit/backoff: 429 → global nextRequestAt from retryAfter; error mapping
  → validate texture property (base64/JSON/allowed host/size) → SkinTexture
  → persist + select + apply + sync           [same as 4.1]
```

### 4.3 Join / server switch

```text
PlayerJoinEvent → PlayerJoinSyncService.sync(player) [async]
  → SkinRepository.getSelection(uuid)          [single SELECT + join to texture]
  → if DB revision > applied revision or first time:
       entity scheduler: SkinApplier.apply(...)
  → cache (uuid → skin, revision)
```

### 4.4 Library page

```text
open library GUI → LibraryRepository.page(player, page, size)  [async]
  → render heads from stored (value, signature)               [entity scheduler]
  → click: entryAt(slot) snapshot → ownership check → select → apply
```

### 4.5 Bedrock (summary; details in bedrock-integration.md)

```text
Bedrock join (Floodgate) → detect via FloodgateApi.isFloodgatePlayer(uuid)
  → if Floodgate/Geyser already provides a Java-compatible textures property
        → consume it (no conversion, no upload)
  → else (if hook APIs expose skin data) → SkinConverter (async) → cached by skin hash
        → persisted as source_type=BEDROCK
  → Java players see the skin through the normal profile property path
```

### 4.6 Velocity network

```text
Velocity: GameProfileRequestEvent (async task) → SkinService.getSelection(uuid)
  → if found → event.setGameProfile(profile with our textures property)
  → relay yuhaskins:sync to backends on change (optimisation only)
Backend:  same DB, join-sync applies the stored skin; shared revision model
          guarantees the latest selection wins even if a message is lost.
```

## 5. Library delivery

| Dependency | Paper | Velocity |
|---|---|---|
| HikariCP, JDBC drivers (sqlite, mysql, postgresql) | **shaded** into the Paper jar (offline-safe single artifact; only the configured backend's driver class is ever loaded) | shaded into `YuhaSkins-Velocity.jar` |
| PacketEvents (`packetevents-spigot` / `packetevents-velocity` + `packetevents-api`, GPL-3.0) | **shaded unrelocated** (not on Maven Central → library loader cannot fetch it; ~5.7 MB) | shaded |
| Adventure, brigadier, Paper/Velocity API | provided by the platform | provided by the platform |
| Caffeine, Gson | `libraries:` (Paper provides Gson at runtime, declared compileOnly) | shaded (only what the proxy needs) |

Rationale: Paper's `libraries:` loader only resolves from Maven Central, which
would force an internet fetch on first startup and break offline servers. A single
shaded artifact keeps installation trivial and offline-capable; unused drivers are
never *loaded* (HikariCP gets an explicit `driverClassName`). Adventure and Gson are
**not** shaded — the plugin classloader is child-first, so a second copy would make
our `Component`s a different class than the server's on Paper 26.x. PacketEvents is
bundled because the only zero-install options are bundling or requiring the
external PacketEvents plugin; the spec calls PacketEvents a required dependency and
bundling is the documented supported pattern (`PacketEvents.setAPI(...)`); it can
be skipped entirely via `integrations.packetevents.enabled: false`. Velocity's
artifact must work on a proxy without Maven, so it bundles everything.

## 6. Threading & scheduling

| Concern | Abstraction | Paper/Folia | Velocity |
|---|---|---|---|
| player-bound work (GUI, apply) | `EntityExecutor` | `Entity#getScheduler()` (Folia-safe on Paper too) | n/a |
| global work | `GlobalExecutor` | `Server#getGlobalRegionScheduler()` | proxy scheduler |
| async I/O | `AsyncExecutor` | `AsyncScheduler` + dedicated bounded pool | Velocity async scheduler + bounded pool |
| HTTP | `java.net.http.HttpClient` (async) | same | same |
| JDBC | bounded dedicated pool | same | same |

Folia detection: `ServerBuildInfo.buildInfo().isBrandCompatible(Key.key("papermc","folia"))`
with `Class.forName("io.papermc.paper.threadedregions.RegionizedServer")` as fallback;
the four schedulers exist on regular Paper so one code path covers both.

## 7. Version-adapter layer

`common` defines `PlatformAdapter` (schedule, profile apply, open inventory,
message player, register commands). Paper implements it. Version differences are
handled by capability flags probed at startup (`hasDialogApi`, `hasPacketEventsRefresh`,
`hasProfileApi`) — not by reflection per call. If a future API drift forces it, a
separate `platform:paper-modern` source set compiled against 26.4.1 is introduced
and selected at runtime by `ServerBuildInfo`/version; this is a documented
contingency, not current design.

## 8. Public API (`api`)

```java
public interface SkinService {
    CompletableFuture<Optional<SkinTexture>> getSelectedTexture(UUID player);
    CompletableFuture<?> applyFromUsername(UUID player, String username);
    CompletableFuture<?> applyFromUrl(UUID player, String url);
    CompletableFuture<?> clear(UUID player);
    CompletableFuture<SkinLibraryPage> getLibraryPage(UUID player, int page, int size);
    Optional<SkinTexture> cachedTexture(UUID player);
}

public interface YuhaSkinsApi { SkinService skins(); }   // resolved via Bukkit ServicesManager
```

Events (Paper, async where external I/O is involved):
- `AsyncSkinChangeRequestEvent` (before resolution; cancellable, no player object
  mutation allowed off-thread)
- `SkinChangedEvent` (after apply; carries uuid, old/new texture hash, source)

Velocity exposes the same `api` types (in `platform:velocity`) so a network plugin
can consume it; the `api` module itself is platform-neutral.

## 9. Configuration surface (files)

```text
plugins/YuhaSkins/
├── config.yml          general: debug, request cooldowns, refresh mode, anvil/dialog preference, defaults
├── database.yml        backend, credentials (env vars), pool, migrations, cleanup
├── cache.yml           TTLs and max sizes per cache
├── gui.yml             every menu (slots, materials, textures, names, lore, actions)
├── integrations.yml    packetevents, floodgate, geyser, placeholderapi toggles
├── permissions.yml     documented defaults (read as documentation; runtime reads the code defaults)
└── i18n/en_US.yml, i18n/id_ID.yml
```

Validation at startup: every config value type-checked; invalid entries fall back
to defaults with a single consolidated warning. Secrets never logged.

## 10. Error model

- One exception hierarchy: `SkinServiceException` with typed reasons
  (`NETWORK`, `RATE_LIMITED`, `INVALID_INPUT`, `NOT_FOUND`, `STORAGE`, `PERMISSION`,
  `INTERRUPTED`), each mapping to a message key.
- Failures never propagate to the server thread as thrown exceptions from async
  callbacks; every async path terminates in a `whenComplete` that reports to the
  player (if online) or logs once at WARN (if anonymous).
- An external API being down degrades to a clear message; the plugin stays enabled.

## 11. Rejected architectural alternatives

| Alternative | Why rejected |
|---|---|
| Single fat JAR with everything shaded | Violates platform isolation; Paper needs 18 MB of drivers for a standalone server that may not use them |
| paperweight / NMS mappings (SkinsRestorer approach) | NMS is unobfuscated from 26.1; mapping modules are a maintenance burden and unnecessary when Paper API suffices |
| Redis / message broker for cross-server sync | Unnecessary dependency for a per-player selection; DB revision + join-sync is sufficient and simpler (spec forbids mandatory Redis) |
| Polling the DB for changes | Polling waste; join-sync + plugin message push covers every real case |
| GUI rendered on the Velocity proxy | Needs a binary page protocol to backends and complicates the backend (GUI is backend-side; documented limitation) |
| Separate Gradle modules per integration/DB | No lifecycle separation benefit; hooks are contained packages |
| Separate source sets per MC version for everything | Only needed if API drift appears (contingency §7); premature now |
