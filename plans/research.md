# Research — YuhaSkins

Date of research: 2026-12-19. Sources: official documentation, official repositories
(source inspection), official APIs. Every architectural decision below cites its
source; alternatives considered are recorded with the reason for rejection.

---

## A. Verified facts (measured during Stage 0/1)

| # | Finding | Source / method |
|---|---|---|
| A1 | Paper 1.20–1.21.11 runs on **Java 21**; Paper 26.1+ runs on **Java 25** | docs.papermc.io/paper/getting-started/ (Requirements table) |
| A2 | `paper-api 1.21.11-R0.1-SNAPSHOT` is class file **65** (Java 21); `paper-api 26.4.1.build.75-alpha` is class file **69** (Java 25) | downloaded jars, `od` on class headers |
| A3 | JDK 25 `javac --release 21` **accepts** dependencies compiled for Java 25 class file 69 — compiling `platform/paper` with `release=21` against `paper-api 26.4.1` is technically possible | local `javac` experiment (`T.java` against both jars) |
| A4 | `io.papermc.paper.dialog` package (Dialog API: `Dialog.create`, `TextDialogInput`, `DialogResponseView.getText`) exists in **both** 1.21.11 and 26.4.1 with identical public signatures for the parts we need | `unzip -l` + `javap` on both paper-api jars |
| A5 | Latest stable PacketEvents is **2.15.1** (GitHub release 2026-12-08, supports Minecraft 26.4; "26.4 fixes" in 2.15.1). Coordinates `com.github.retrooper:packetevents-spigot|velocity:2.15.1` from repo.codemc.io; the stale `packetevents/spigot` artifact path only goes to 2.3.0 — must not be used | docs.packetevents.com/development-setup, api.github.com releases, repo.codemc.io HTTP 200/404 probes |
| A6 | Latest Paper build is `26.4.1` build 75 (2026-12-19); API versions `1.21.11-R0.1-SNAPSHOT` and `26.4.1.build.75-alpha`; **api.papermc.io v2 is sunset (410)** — use Fill API v3 (`fill.papermc.io`) for server jar download in CI | fill.papermc.io, repo.papermc.io metadata |
| A7 | Latest Velocity API is `4.4.1` (2026-12-15) | repo.papermc.io velocity-api metadata |
| A8 | Floodgate API snapshots: `2.2.5-SNAPSHOT` line; Geyser API: `2.12.2-SNAPSHOT` line | repo.opencollab.dev metadata |
| A9 | PlaceholderAPI `2.12.3` | repo.extendedclip.com metadata |

---

## B. SkinsRestorer (primary inspiration)

Sources: https://github.com/SkinsRestorer/SkinsRestorer (default branch `dev`,
version `15.12.8-SNAPSHOT`, GPL-3.0, 720★, 104 open issues), source files on the
`dev` branch. See also skinsrestorer.net/docs.

### B1. Layout and build
- Modules: `api` (published API), `shared` (core), `bukkit`, `bungee`, `velocity`,
  `universal`, `mod-common/-fabric/-neoforge`, `multiver:*` (version abstraction),
  `mappings/mc-<ver>` (25 NMS mapping modules), `test` (Testcontainers + MineSkin +
  Mojang integration tests), `build-data`, `scissors`.
- Gradle Kotlin DSL, wrapper 9.9.3, config cache + parallel; Conventions in `buildSrc`
  (`sr.base-logic` Java 25 toolchain; `sr.platform-logic` downgrades platform jars to
  **Java 8 bytecode** with `jvmdowngrader`).
- Libraries: Gson, ConfigMe fork, Incendo Cloud (commands), Adventure 5.2, MariaDB
  JDBC / PostgreSQL, HikariCP, authlib, XSeries, bStats, Floodgate, ViaVersion,
  `net.lenni0451:Reflect`.
- `plugin.yml`: `api-version: 1.13`, `folia-supported: true`, `load: STARTUP`,
  softdepends ProtocolLib/ViaVersion/Floodgate/PlaceholderAPI/MiniPlaceholders.

### B2. Skin application (Bukkit/Paper) — the reference flow
- **Modern Paper**: `PaperSkinApplier` — `player.getPlayerProfile()`, remove
  `textures` `ProfileProperty`, add `ProfileProperty("textures", value, signature)`,
  `player.setPlayerProfile(profile)`, `player.sendHealthUpdate()`. No manual
  property reflection, no extra refresh for viewers on modern Paper.
- Legacy/Spigot/Folia/modded paths use reflectively rewritten `GameProfile`
  properties (`BukkitPropertyApplier`) + per-version refresh via 25 mapping modules
  (`ClientboundPlayerInfoRemovePacket`, `ClientboundPlayerInfoUpdatePacket.createPlayerInitializing`,
  conditional `ClientboundRespawnPacket`, abilities, teleport, `resetSentInfo`,
  `sendAllPlayerInfo`, mob effects) or reflection-only NMS for Spigot.
- ViaBackwards workaround: `ViaWorkaround.sendCustomPacketVia` (issue #2167 shows this
  path is fragile).
- Login-time application: Paper fast path mutates profile on
  `AsyncPlayerPreLoginEvent.getPlayerProfile()` (`event.getPlayerProfile().setProperty(...)`);
  plain Bukkit applies async on join with 1-tick sync delay.

### B3. Signed textures
- Property `textures` = Base64(JSON) `{timestamp, profileId, profileName,
  signatureRequired, textures: {SKIN: {url, metadata:{model}}}}`, value+signature
  both required (`SkinProperty.tryParse` rejects empty). Texture hash = URL with
  `https://textures.minecraft.net/texture/` stripped. Variant `slim` → `SkinVariant.SLIM`.
- Mojang profile fetched with `?unsigned=false`; MineSkin signs URL skins with its
  shared accounts (noted in `PropertyUtils` javadoc). Unsigned synthetic values are
  used for hardcoded/custom heads.
- `EMPTY_SKIN` sentinel = `SkinProperty.of("", "")`.

### B4. Storage
- Engines: `FILE` (default), `MYSQL`, `POSTGRESQL` — **no SQLite**.
- Tables: `cache(name uuid timestamp)`, `cooldowns`, `players(uuid, skin_identifier,
  skin_variant, skin_type)`, `player_history`, `player_favourites`,
  `player_skins(uuid, last_known_name, value, signature, timestamp)` (payload),
  `url_skins(url, mine_skin_id, value, signature, skin_variant)` (payload),
  `custom_skins(name, display_name, value, signature)`.
- Player selection = **reference row** (`skin_identifier` + `skin_type`), payloads
  stored once per source; TTL refresh `storage.skinExpiresAfter` (15 min) /
  `storage.uuidExpiresAfter` (60 min) with JSON `timestamp` comparison so a cached
  payload is only overwritten when Mojang returns a newer timestamp.
- File adapter writes per-entity files (uuid.player, uuid.playerskin,
  <sha256(url)>_<variant>.urlskin, cooldown files, mojangcache).

### B5. MineSkin
- `POST https://api.mineskin.org/v2/generate`, 90 s timeout, JSON body
  `{variant: classic|slim|unknown, name: null, visibility: public|unlisted|private,
  cape: null, url: <url or data:image/png;base64,...>}`; optional
  `Authorization: Bearer <key>` (`api.mineskinAPIKey`, default "key" = absent);
  `mineskinSecretSkins` → `visibility=unlisted`. Response
  `skin.texture.data.value/signature`, `skin.uuid`, `rateLimit.next.relative`
  (used for `nextRequestAt`), errors `rate_limit`, `failed_to_create_id`,
  `skin_change_failed` (+6 s retry), `no_account_available`, `invalid_api_key`
  (with detailed reason). Client-side `Semaphore(5)`, `MAX_RETRIES=5`, retries on
  IOException ×3. Also a private `axolotl:` URL scheme decrypted through a
  SkinsRestorer-operated endpoint (`Axolotl URL decryption`, issue #2175) — a
  private service, **not applicable to us**.

### B6. Proxy (Velocity/Bungee)
- `GameProfileRequestEvent` (`EventTask.async`) → `event.setGameProfile(skinApplier.updateProfileSkin(...))`.
- Proxy applies to the player's GameProfile and pushes plugin message `SkinUpdateV3`
  (binary codec, ack id) to the current backend via channel `sr:messagechannel`;
  backend applies on receipt and acks. `ProxyAckTracker` tracks unacked servers
  (warns after 3 attempts).
- Backend in "proxy mode" only runs `/sr dump`, `/sr status` + message listener;
  API/storage only when `proxyMode.api=true` **and** DB is MySQL/PostgreSQL
  (file storage cannot be shared). Multi-server GUI runs on the proxy and pushes
  pages to backends (`guiActionList`).

### B7. Known limitations (open issues, ~100 scanned)
- Mojang API flakiness/rate limits (multi-provider chain incl. SR's own
  `eclipse.skinsrestorer.net` cache proxy) — a private cache service we cannot use.
- Skin cache TTL confusion: "Skin Doesn't Update When Joining" (#2157); `update`
  semantics.
- Refresh/tab-list problems: forced tab-list mixin not configurable (#2159); skins
  not updating for all viewers (#2112/#2107/#2106 Fabric); ViaBackwards refresh
  NoSuchElement (#2167); unsupported-version refresh mapping gap (#2124).
- **Floodgate/Bedrock: SkinsRestorer does not provide Bedrock skins** — its login
  resolution explicitly returns empty for Floodgate players (#1324 nickname
  prefix issue too). BedrockSkinRestorer exists separately for that.
- Proxy: silent failure when backend lacks SR (#2145), multi-Velocity (#1313/#1473),
  proxy-mode API requires shared SQL (#2015), FILE→SQL migration missing (#848).
- API gaps: no history lookup (#1824), no skin name lookup (#1381).

### B8. What we take vs. what we reject

| Take | Reject (and why) |
|---|---|
| Reference-row selection + content-addressed payload storage (fits `ys_skin_textures`) | SR's 25 mapping modules + reflective GameProfile/NMS refresh for our targets: we support Paper/Folia only, where `PlayerProfile` API works; NMS mappings are a maintenance burden (open issue #2124) |
| Mojang `?unsigned=false` sessionserver + texture hash dedupe | SR's `eclipse.skinsrestorer.net` cache proxy and `axolotl:` URL scheme: private services, not documented, not available |
| MineSkin v2 `/generate` with `variant` + `Authorization: Bearer` | SR's file storage backend (we need shared storage for Velocity; SQLite covers standalone) |
| Per-player single-flight + global rate-limit window | SR's Incendo Cloud command framework (extra dependency; Brigadier/Paper command registration is native and enough for our tree) |
| Plugin messaging `SkinUpdateV3`-style push as an *optimisation* on top of DB truth | SR's ack/version handshake (adds complexity; our DB revision model already guarantees correctness — documented in packet-design.md) |
| Floodgate UUID detection + shared DB identity | SR's proxy GUI on the proxy (our GUI runs on the backend; DB is the truth; proxy GUI needs binary protocol push — future work, documented) |

---

## C. PacketEvents

- Coordinates: `com.github.retrooper:packetevents-spigot:2.15.1` (Paper/Spigot/Folia),
  `com.github.retrooper:packetevents-velocity:2.15.1`; repository
  `https://repo.codemc.io/repository/maven-releases/` (+ snapshots). Modules also
  include `bungeecord`, `fabric`, `sponge`.
- Bundling vs plugin: documented at
  https://docs.packetevents.com/development-setup/ and
  https://docs.packetevents.com/introduction/the-problem-of-bundling/ — either load
  as a separate installed plugin or **bundle** the library (our choice: bundle via
  Paper library loader and initialise ourselves when no external instance is found;
  velocity side bundles via Shadow, `packetevents-velocity` is small).
- Supported MC versions: release notes claim current-version support including 26.4
  (2.15.x "support for Minecraft 26.4", "fixes for 26.4" in 2.15.1); spigot module
  documented to work on Paper/Purpur/Folia.
- Listener API: `PacketListener` + `PacketListenerAbstract`, `PacketListenerPriority`,
  `PacketEvents.getAPI().getEventManager().registerListener(...)`. Wrappers
  (`WrapperPlayServerPlayerInfoUpdate`, `WrapperPlayServerPlayerInfoRemove`,
  `WrapperPlayServerRespawn`), `ProtocolLibrary`-style version awareness.
- Performance guidance (docs FAQ): keep listeners light, avoid heavy work in
  callbacks; the library itself handles version mapping internally.

## D. MineSkin API

Sources: https://docs.mineskin.org/ , live OpenAPI specs `https://api.mineskin.org/v2/openapi.json`
and `https://api.mineskin.org/openapi.yml` (probed 2026-12-19), GitHub
`MineSkin/api.mineskin.org` (archived V1 source), `MineSkin/docs`,
`InventivetalentDev/MineskinClient` (official Java SDK, MIT, v3.2.7, 2026-10-20).

### D1. Endpoints (V2 is current)
- Base `https://api.mineskin.org`. V2: `POST /v2/generate` (sync, docs say "not
  recommended"), **`POST /v2/queue`** (200 done / 202 accepted, recommended),
  `GET /v2/queue`, `GET /v2/queue/{jobId}` (poll ≤ 1/s per job), `GET /v2/skins/{uuid}`,
  `GET /v2/me`. `GET /v2/delay` is deprecated. Legacy V1 (`/generate/url`, …) is
  legacy; **`/v1/...` paths do not exist** (404). `POST /v1/generate` as used by
  some older docs is not a thing.
- Queue job statuses: `unknown|waiting|active|failed|completed`; `job.result`
  holds the skin when completed.

### D2. Requests
- URL mode (JSON): `{"url": "...", "variant": "classic|slim|unknown"(optional),
  "name"(optional ≤48), "visibility": "public|unlisted|private", "cape"(optional)}`.
  URL max 256 chars, must be `http(s)://` or a `data:image/png;base64,...` URI
  (≤ 26,668 chars ≈ 20 KB PNG). The image must be a **PNG 64×64 or 64×32, ~1–20 KB**;
  MineSkin HEADs the URL and requires `Content-Type: image/png` and
  `Content-Length` in range.
- MineSkin blocks `localhost`, `127.0.0.1`, `0.0.0.0`, `::1`, `192.168.*`, `10.*`,
  `172.16–31.*` itself (`blocked_url_host`), follows redirects (max 5) only for
  `novask.in, imgur.com, i.imgur.com, mineskin.org, minesk.in, api.mineskin.org`.
  It also rewrites common hosts (imgur, NameMC, minecraftskins, novaskin,
  minesk.in). **We still validate HTTPS + public host ourselves** (defence in depth
  and spec requirement).
- File mode: `multipart/form-data` field `file` (image/png).
- User mode: `{"user": "<uuid>"}` copies/re-signs a player's current skin.

### D3. Response (V2)
```
{ success, skin: { uuid, shortId, name, visibility, variant,
    texture: { data: { value, signature }, hash: {skin, cape}, url: {skin, cape} },
    generator: {...}, duplicate }, rateLimit: { next: {absolute, relative},
    delay: {millis, seconds}, limit: {minute:{used,limit,remaining,reset}, hour:{...}} },
  usage, warnings, messages, links }
```
- Signed property = `skin.texture.data.value` + `skin.texture.data.signature`.
  `duplicate: true` = identical image already generated (no new upload).
- Errors: `{success:false, errors:[{code,message}], rateLimit}`. Codes: 400
  `invalid_image`, `invalid_image_url`, `invalid_user`, `rate_limit`(429),
  `invalid_content_type`(415), `missing_file`, `invalid_api_key`,
  `validation_error`, `blocked_url_host`, `invalid_request`; 5xx
  `skin_change_failed`, `invalid_skin_data`, `generator_timeout`, `job_failed`,
  `no_account_available`, `internal_error`; 404 `not_found`.
- Headers: `X-RateLimit-Limit/Remaining/Reset/Delay/NextRequest`; `Retry-After` only
  on 429.

### D4. Auth & limits
- `Authorization: Bearer <key>` (keys from account.mineskin.org/keys), **User-Agent
  required** (keys can restrict agents/IPs → `invalid_api_key` with detail).
- Anonymous (no key): strict limits — observed live on `POST /v2/queue`:
  `limit 10/min`, `60/hour`, `delay 6 s`. Free key: 20/min (1 per 3 s); paid tiers
  higher. Free tiers process 1 skin at a time even via queue.
- Client guidance: schedule with `rateLimit.next.relative` / `delay.millis`, poll
  jobs ≥ 1 s apart, cache (`duplicate` returns same skin), always send User-Agent
  and API key when available.

### D5. Decision
- Use our own small `MineSkinClient` on JDK `HttpClient` (async), **not** the
  official `org.mineskin:java-client:3.2.7` (SDK): the SDK lives on a third-party
  repository (`repo.inventivetalent.org`) not otherwise needed, pulls jsoup/okhttp
  variants, and hides the rate-limit/backoff semantics we need to control. A thin
  client is ~250 lines, fully testable against a stub HTTP server, zero transitive
  deps. (SDK recorded as considered alternative.)
- Primary call: **`POST /v2/queue`** then `GET /v2/queue/{jobId}` poll every 2 s
  (max 60 s, then fail with `generator_timeout`-style message). If the queue
  endpoint answers 404/405 (older deployment), fall back to `POST /v2/generate`
  (90 s timeout). Global rate limiter: single `nextRequestAt` computed from
  `rateLimit.next.relative`, serialised per process; bounded per-player single-flight.
- We do **not** implement MineSkin's data-URL mode, file upload, user mode, or URL
  rewrites in 1.0.0 (not required by the spec; URL mode with validated https URL is
  the feature).

---

## E. Mojang APIs

Live probes 2026-12-19. Mojang publishes no Java-API documentation page; the
community wiki (minecraft.wiki/w/Mojang_API, adapted from wiki.vg) is the de-facto
reference and is cited where a claim is not directly observable.

| Purpose | Endpoint | Verified status | Notes |
|---|---|---|---|
| Name → UUID | `GET https://api.mojang.com/users/profiles/minecraft/<name>` | **200 live** (`Notch` → `069a79f4…`, case-insensitive), 404 for unknown, 400 for malformed | response header `x-minecraft-rate-limit-result: UNDER_LIMIT/OVER_LIMIT` |
| Name → UUID (current-gen) | `GET https://api.minecraftservices.com/minecraft/profile/lookup/name/<name>` | 200 live (`Dream` → `ec70bcaf…`) | used as fallback |
| Bulk name → UUID (≤10) | `POST https://api.mojang.com/profiles/minecraft` or `…/minecraft/profile/lookup/bulk/byname` | 200 live | not needed for 1.0.0 (single lookups, cached) |
| UUID → current name | `GET https://api.minecraftservices.com/minecraft/profile/lookup/<uuid>` | 200 live | optional display metadata |
| UUID → textures | `GET https://sessionserver.mojang.com/session/minecraft/profile/<uuid>?unsigned=false` | **200 live, signed** (Notch: 684-char signature, JSON `signatureRequired:true`) | omitting `unsigned=false` returns **no signature**; 204 = no profile; 400 = invalid UUID |
| Name history | `GET https://api.mojang.com/user/profiles/<uuid>/names` | **REMOVED (404)** since 2022-09-13, no replacement | confirms spec's "resolve current profile, never assume username is permanent" |
| Public keys | `GET https://api.minecraftservices.com/publickeys` | unauthenticated | for optional signature verification (not needed to apply) |
| Skin upload / profile edit | `https://api.minecraftservices.com/minecraft/profile/skins` (PUT JSON url / POST multipart) | requires a Microsoft/Minecraft account access token (Xbox → XSTS → `login_with_xbox`), account must own Java | **not used by YuhaSkins** (we are not a skin uploader) |
| 429 behaviour | — | verified: 429, **empty body**, no `Retry-After`, only `x-minecraft-rate-limit-result: OVER_LIMIT` | recover observed ≈ 3 s; community numbers: ~200 req/2 min per IP (sessionserver), older figures 600/10 min |

Decisions:
- **Resolve usernames by current lookup every time (subject to cache TTL)**, never
  cache "username = identity" permanently. Name→UUID TTL 30 min; UUID→textures TTL
  6 h; negative results 2 min. `/skin update` bypasses cache.
- Only official Mojang hosts (`api.mojang.com`, `api.minecraftservices.com`,
  `sessionserver.mojang.com`) are accepted for profile data. Third-party fallbacks
  (ashcon — currently 429ing from our probes; mc-heads/Crafatar/PlayerDB — images or
  names only, no signed textures) are **rejected for 1.0.0**; a config-level
  optional fallback is not built (keeps trust boundary small). Recorded as future
  work if Mojang instability demands it.
- 429 handling: no `Retry-After`, so exponential backoff (3 s, 10 s, 30 s cap)
  with a per-host request pacing limiter (default max 20 requests / 30 s, well
  below the documented ~200/2 min) and a circuit breaker that fails fast for 30 s
  after 5 consecutive 429/5xx.

---

## F. Paper / Folia / Velocity / Adventure / PlaceholderAPI

### F1. Paper
- Runtime Java: 1.20–1.21.11 → **Java 21**; 26.1+ → **Java 25**
  (docs.papermc.io/paper/getting-started/; Fill API `java.version.minimum` per
  version confirms 21 for 1.21.11 and 25 for 26.4.1).
- `paper-api` coordinates `io.papermc.paper:paper-api`, repo
  `https://repo.papermc.io/repository/maven-public/`. Version naming: `{VERSION}-R0.1-SNAPSHOT`
  for ≤ 1.21.11 (no per-build pinning except resolved snapshot timestamp), and
  `{VERSION}.build.N-stable|-alpha` for 26.1+ (e.g. `26.4.1.build.75-alpha`).
- **paperweight is only for NMS access** (docs.papermc.io/paper/dev/userdev/), not
  needed for us. Plain `compileOnly(paper-api)` is the documented default.
- `plugin.yml`: `api-version` valid values 1.13–26.3. Setting `api-version: '1.21'`
  makes servers older than 1.21 refuse to load the plugin and is accepted by 26.x
  (newer servers accept older api-versions). `paper-plugin.yml` + bootstrap is
  experimental, supported since 1.19.3, but replaces `commands:` with Brigadier and
  adds complexity — we keep classic `plugin.yml` with `load: STARTUP`,
  `api-version: '1.21'`, `folia-supported: true`, `softdepend: [PlaceholderAPI,
  Floodgate, Geyser, PacketEvents]`.
- **`libraries:` in plugin.yml downloads only from Maven Central** (configurable
  only via server system property/env `PAPER_DEFAULT_CENTRAL_REPOSITORY`). PacketEvents
  is **not on Maven Central** (verified 404); HikariCP, sqlite-jdbc,
  mysql-connector-j, postgresql, caffeine, gson are. Consequence: DB libs via
  `libraries:`, PacketEvents **must be shaded** if we don't require an external
  PacketEvents plugin.
- Fill API v2 (`api.papermc.io`) is sunset (HTTP 410); use Fill v3
  (`https://fill.papermc.io/v3/projects/paper/versions/{v}/builds`) for CI downloads.

### F2. Paper Dialog API
- Dialogs = MC 1.21.6 feature; **Paper developer API in 1.21.7+**
  (docs.papermc.io/paper/dev/dialogs/). Verified present in paper-api 1.21.11 and
  26.4.1 (`io.papermc.paper.dialog.Dialog`, `DialogResponseView`;
  `io.papermc.paper.registry.data.dialog.input.DialogInput` with `text(...)` and
  `numberRange(...)`).
- Build: `Dialog.create(builder -> builder.base(DialogBase.builder(title)…).type(DialogType.confirmation(...) or multiAction(...)).inputs(List.of(DialogInput.text("input", label)…)))`.
  Show with **`player.showDialog(dialog)`** (Adventure `Audience#showDialog(DialogLike)`),
  close with `player.closeDialog()`.
- Responses: listen to **`io.papermc.paper.event.player.PlayerCustomClickEvent`**,
  check `event.getIdentifier()`, read `event.getDialogResponseView().getText("input")`.
  (Custom-click callbacks via `DialogAction.customClick` exist too; the event is
  simpler for our per-player state and needs no callback registry.) `getPlayer()`
  on the event is obtained by casting `getCommonConnection()` to `PlayerGameConnection`
  per docs — verify exact accessor at compile time; never call off-thread.
- Runtime detection without hard-linking: `Class.forName("io.papermc.paper.dialog.Dialog")`
  + `Class.forName("io.papermc.paper.event.player.PlayerCustomClickEvent")`, and keep
  all Dialog-referencing code in a separate provider class loaded only after the
  gate passes (JVM resolves referenced classes lazily at first active use).
- Version matrix: 1.21.0–1.21.6 → Anvil fallback; 1.21.7+ and 26.x → Dialog.

### F3. Folia
- Official detection: `ServerBuildInfo.buildInfo().isBrandCompatible(Key.key("papermc","folia"))`
  (verified `io/papermc/paper/threadedregions/RegionizedServer.class` is absent from
  paper-api and can serve as fallback check).
- Schedulers (package `io.papermc.paper.threadedregions.scheduler`):
  `server.getGlobalRegionScheduler()`, `server.getRegionScheduler()`,
  `entity.getScheduler()` (EntityScheduler; delay/period ≥ 1 tick; retired
  callback), `server.getAsyncScheduler()`. **They also exist on regular Paper**
  (same API), so one code path works everywhere. `BukkitScheduler` is explicitly
  "designed for non-Folia servers".
- Rules: player-bound/inventory work → `player.getScheduler()`;
  location/block work → `RegionScheduler`; global state → `GlobalRegionScheduler`;
  I/O → `AsyncScheduler` then hop back to entity/region scheduler.
- `folia-supported: true` alone is not support; real scheduler usage is verified by
  Folia smoke tests.

### F4. Adventure / MiniMessage
- MiniMessage default parser is lenient and never throws for invalid tags (it
  renders them as literal text). Strict mode via `.strict(true)`. Hex: `<#RRGGBB>`
  / `<color:#RRGGBB>`; gradients `<gradient:#a:#b>…</gradient>`; `<shadow>`,
  `<transition>`, `<rainbow>`, standard decorations.
- Legacy: `LegacyComponentSerializer.legacySection()` / `.legacyAmpersand()` or
  builder `.character('&').hexColors()`; supports `§a`, `&#RRGGBB`-style via
  `.hexCharacter('#')`, `§x§r§r§g§g§b§b` Bungee hex. **`&#RRGGBB` is not enabled
  by default** — must be configured.
- Our parsing pipeline (no official "auto-detect" helper exists): expand on this:
  1. Preserve user/config literal text: split on MiniMessage tags; a `<...>` is only
     treated as a tag if it matches a known MiniMessage tag name pattern (validated
     against a compiled regex of tag names incl. `#hex`), otherwise escape it (`\<`).
  2. Convert `&#RRGGBB` → `<#RRGGBB>` and `§x§…` → `<#RRGGBB>`.
  3. If MiniMessage tags remain → `MiniMessage.miniMessage().deserialize(s)`.
  4. Else if `&` codes remain → `LegacyComponentSerializer.builder().character('&').hexColors().build().deserialize(s)`
     (and same for `§`).
  5. Fallback `Component.text(raw)`; never throw to caller.
  For player-supplied strings (names, URLs) we never parse them as MiniMessage — we
  insert them as `Component.text(...)` arguments, preventing tag/click injection.

### F5. Velocity
- Latest 4.4.1 (2026-12-15); **Velocity 4 requires Java 25 to run**
  (docs.papermc.io/velocity/faq, getting-started). Our classes remain class file 65
  (runs on Java 25).
- Coordinates `com.velocitypowered:velocity-api:4.4.1`, repo repo.papermc.io,
  `compileOnly` + `annotationProcessor` (`@Plugin` generates `velocity-plugin.json`).
  Constructor injection with `@Inject`; entry `ProxyInitializeEvent`.
- Events (`com.velocitypowered.api.event.*`, `@Subscribe` from Velocity):
  `PreLoginEvent` (`event.connection`), `LoginEvent` (`event.connection` in 4.x!),
  `PostLoginEvent`, `GameProfileRequestEvent` (`event.player`) — **canonical skin
  injection point**: `event.getGameProfile()` / `setGameProfile(GameProfile)` (immutable;
  `addProperty(new GameProfile.Property("textures", value, signature))`).
  `Player#setGameProfileProperties(List<GameProfile.Property>)` for post-login.
  Async: return `EventTask.async(...)` | take `Continuation` | `EventTask.withContinuation`.
- Forwarding: `modern` (Paper `proxies.velocity.*`), legacy, bungeeguard
  (docs.papermc.io/velocity/player-information-forwarding/) — modern recommended
  and required for UUID consistency + Floodgate backend API.
- Plugin messaging: `proxyServer.getChannelRegistrar().register(MinecraftChannelIdentifier.from("yuhaskins:sync"))`,
  `PluginMessageEvent` (`event.setResult(ForwardResult.handled())` to consume),
  `server.sendPluginMessage(id, bytes)` (Player#sendPluginMessage goes to the client,
  not the backend).
- `GameProfileRequestEvent` is `@AwaitingEvent` → we run async DB read with a
  timeout (e.g. 1.5 s) and apply if resolved, otherwise let login proceed with the
  vanilla profile (backend join-sync still applies the selection afterwards).

### F6. PlaceholderAPI
- `me.clip:placeholderapi:2.12.3`, `compileOnly`, repo `https://repo.extendedclip.com/releases/`
  (or repo.helpch.at/releases). Soft-depend `PlaceholderAPI` in plugin.yml.
- Internal expansion: extend `PlaceholderExpansion`, implement `getIdentifier()`
  (`yuhaskins`), `getAuthor()`, `getVersion()`, `persist() → true`,
  `onRequest(OfflinePlayer, String)` (works offline, returns null for unknown
  params). Register in enable when `Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")`.
- Placeholders implemented (documented in docs/placeholderapi.md):
  `%yuhaskins_player_skin%` (source display name), `%yuhaskins_player_skin_source%`
  (`MOJANG|MINESKIN_URL|LIBRARY|BEDROCK|NONE`), `%yuhaskins_saved_skins%` (count),
  `%yuhaskins_skin_name%` (library/display name if any), `%yuhaskins_skin_owner%`
  (skin owner/source value, e.g. username), `%yuhaskins_skin_model%` (classic/slim).
  They read from cache only — never block or trigger HTTP inside PAPI requests.

### F7. PacketEvents delivery decision (revised)
- PacketEvents 2.15.1 is GPL-3.0 (compatible with our GPL-3.0) and **not on Maven
  Central**, so Paper's `libraries:` cannot fetch it. Bundling (shading unrelocated
  `packetevents-spigot` + `packetevents-api`, ~5.7 MB total at 2.15.1 — api 5.0 MB,
  spigot 0.16 MB) is the only zero-install path and is supported by PacketEvents
  (`PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this))`, `.load()` in
  `onLoad`, `.init()` in `onEnable`, `.terminate()` in `onDisable`).
- PacketEvents docs discourage bundling (users cannot update it independently).
  We mitigate by: pinning the latest version, keeping PacketEvents optional at
  runtime (if init fails, YuhaSkins continues with Paper API only), and documenting
  it. `integrations.packetevents.enabled: false` skips initialisation entirely.

---

## G. Floodgate / Geyser / Bedrock

Full detail in `plans/bedrock-integration.md`. Research highlights:

- Floodgate already converts Bedrock skins to Java-compatible signed `textures`
  properties (GeyserMC Global API, which uses MineSkin internally) and delivers
  them via `floodgate:skin` / WebSocket → `SkinApplyEvent` → GameProfile/Velocity
  profile property replacement. **We consume that; we do not re-upload.**
- Floodgate UUID = `new UUID(0, xuid)` (`00000000-0000-0000-xxxxxxxxxxxxxxxx`),
  `FloodgateApi.getInstance().isFloodgatePlayer(uuid)` covers linked accounts.
- Official APIs: `org.geysermc.floodgate:api:2.2.5-SNAPSHOT` and
  `org.geysermc.geyser:api:2.12.2-SNAPSHOT` from `https://repo.opencollab.dev/main/`
  (only SNAPSHOT versions are published for these APIs; pin exact versions).
  `send-floodgate-data: true` + shared `key.pem` needed for backend FloodgateApi.
- Official converted-skin lookup: `GET https://api.geysermc.org/v2/skin/{xuid}`
  (GeyserMC Global API) — used as optional Tier 1 fallback.
- Geyser API `SessionSkinApplyEvent` exposes PNG bytes only inside Geyser; not used.
- BedrockSkinRestorer (`ajsea1sy/bedrock-skin-restorer`) is closed source; documented
  behaviour is the Global API lookup + delayed re-apply on join/respawn — compatible
  with our T1 design.
- Capes/persona/4D skins are not representable in Java; out of scope.

---

## H. Other references

- **SQLite** (sqlite.org): WAL mode, `busy_timeout`, single writer; fine for one
  Paper server. JDBC driver `org.xerial:sqlite-jdbc:3.55.0.0` (Maven Central).
- **MySQL** (`com.mysql:mysql-connector-j:26.10.0`, Maven Central) and
  **PostgreSQL** (`org.postgresql:postgresql:42.7.15`, Maven Central): HikariCP
  7.1.0 (Maven Central) pool; Caffeine 3.3.1 for caches; Gson 2.15.0 provided by
  Paper (still declared compileOnly for common tests).
- **Gradle** 9.9.4 wrapper (docs.gradle.org); Kotlin DSL; version catalog
  `gradle/libs.versions.toml`; Foojay toolchain resolver
  (`org.gradle.toolchains.foojay-resolver-convention`) for JDK 21 provisioning.
- **GitHub Actions** (docs.github.com/actions): `actions/checkout@v5`,
  `actions/setup-java@v5` (temurin, cache `gradle`), `gradle/actions/setup-gradle@v4`,
  `actions/upload-artifact@v4`, `actions/download-artifact@v4`,
  `softprops/action-gh-release` or `gh release create` (prefer built-in `gh` to
  avoid an unpinned third-party action). GitHub-hosted `ubuntu-latest` has Docker
  (for Testcontainers and compose).
- **GPL-3.0** (gnu.org/licenses/gpl-3.0.html; LICENSE text taken from SPDX
  `GPL-3.0-only`): project license; compatible with PacketEvents (GPL-3.0) shading.
  Dependency-review policy: allow MIT/Apache-2.0/BSD/GPL-3.0-compatible; reject
  AGPL and proprietary.
