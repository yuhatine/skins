# Bedrock Integration — YuhaSkins

Goal: Java players see Bedrock (Geyser/Floodgate) players' skins correctly, with
zero impact when Floodgate/Geyser are absent. Implementation is deliberately
**consumer-first**: we prefer consuming what the Geyser/Floodgate stack already
provides instead of duplicating its upload pipeline.

## 1. What already exists (verified)

- **Floodgate already injects a Java-compatible `textures` property** for Bedrock
  players. GeyserMC's Global API converts the Bedrock skin and signs it (it uses
  MineSkin internally); the result is delivered to the server as
  `value` + `signature` via:
  - Geyser → plugin message `floodgate:skin` (when Geyser is the only subscriber),
  - Floodgate's `SkinUploadSocket` (WebSocket `wss://api.geysermc.org/ws`) →
    `SkinApplyEvent` → `SpigotSkinApplier`/`VelocitySkinApplier`, which replaces the
    `textures` property on the GameProfile / Velocity profile properties and
    refreshes viewers.
  Sources: geys ermc.org/wiki/floodgate/features (skin uploading section),
  Floodgate `SkinApplyEvent`, `SpigotSkinApplier`, `VelocitySkinApplier`, Geyser
  `FloodgateSkinUploader` (see research §G).
- Floodgate seeds a signed default "GeyserMC" Steve texture at login for
  online-mode compatibility (commit `00b8b1b`); Geyser recognises its own texture
  URL and ignores it while waiting for the real skin.
- Floodgate UUIDs: `new UUID(0, xuid)` → `00000000-0000-0000-<xuid hex>`;
  `FloodgateApi.isFloodgatePlayer(uuid)` covers linked accounts;
  `isFloodgateId(uuid)` is a format check only.
- API coordinates: `org.geysermc.floodgate:api:2.2.5-SNAPSHOT`
  (`FloodgateApi.getInstance()`), `org.geysermc.geyser:api:2.12.2-SNAPSHOT`
  (`GeyserApi.api()`). Backend Floodgate API usage requires proxy
  `send-floodgate-data: true` + shared `key.pem`.

## 2. Strategy (three tiers)

| Tier | Trigger | Action | Cost |
|---|---|---|---|
| **T0 — consume (default)** | Player has a `textures` property already (Floodgate/Geyser applied it, or the player has a Java skin) | do nothing; YuhaSkins reads and caches the existing property (`source_type=BEDROCK` when the UUID is a Floodgate UUID and the provider is Floodgate) | zero network |
| **T1 — Global API lookup (optional, `integrations.bedrock.global-api.enabled: true`)** | Floodgate player joins with **no** `textures` property after the grace period (default 10 s) and Geyser/Floodgate is present | `GET https://api.geysermc.org/v2/skin/{xuid}` → if it returns a converted skin with `value`+`signature`, validate and apply it via the normal path; cache by `(xuid, skin hash)` in memory and DB | 1 HTTPS call per new skin, cached |
| **T2 — self-conversion (not in 1.0.0)** | Only if T1 cannot satisfy requirements | convert Bedrock PNG (Geyser `SessionSkinApplyEvent` / Global API) and sign with MineSkin `POST /v2/generate` (upload mode) | expensive, rate-limited; documented as future work, not built in v1 |

T0 is the primary path for the documented requirement "Bedrock skins visible to
Java players", because the Geyser/Floodgate pipeline already does the conversion
and signing. We do **not** re-upload anything. T1 is an opt-in safety net for
setups where the skin upload pipeline is unavailable or fails, mirroring what
BedrockSkinRestorer does via the same public endpoint.

## 3. Grace period and race handling

Geyser uploads the real skin asynchronously **after** the player has spawned
(Geyser deliberately waits for the session to spawn, retrying up to 10×500 ms;
Floodgate retries 10 s if the player is not yet online). Therefore:

1. On join of a Floodgate player, record `bedrockPending=true` with a deadline
   (config `integrations.bedrock.grace-period-seconds`, default 10).
2. Nothing is written to the DB for that player until either:
   - `SkinApplyEvent` fires (T0 → apply + cache + persist), or
   - the grace period expires with no property → T1 lookup (if enabled), else
     "no skin" state (the player keeps Geyser's default Steve/Bedrock skin).
3. If YuhaSkins' own skin selection exists for a Floodgate player (rare but legal),
   the user's explicit selection wins over the auto-detected Bedrock skin, and
   `SkinApplyEvent` handling is skipped for that player (recorded by UUID).

## 4. Detection & data access

- `FloodgateHook`: `FloodgateApi.getInstance().isFloodgatePlayer(uuid)` +
  `getPlayer(uuid)` (works in pre-login), XUID via `FloodgatePlayer.getXuid()`.
- `GeyserHook`: `GeyserApi.api().isBedrockPlayer(uuid)`; `connectionByUuid(uuid).xuid()`
  when a Geyser API is present. Geyser runs on the Velocity proxy in a typical
  network; backend access to Geyser API is optional.
- Skin property access: the Java `textures` property already on the profile
  (Paper `PlayerProfile#getProperties` / Velocity `getGameProfileProperties`).
- Global API (T1): `GET https://api.geysermc.org/v2/skin/{xuid}` (official,
  documented on geys ermc.org/wiki/api). Response parsing is defensive: only accept
  when `value` decodes to a valid texture JSON with an allowed `textures.SKIN.url`
  host and a signature of plausible size. Empty/invalid responses → no action,
  retried once after 30 s (single-flight per xuid).
- Never read internal Geyser/Floodgate classes (no reflection into `core`); only
  documented API classes and the documented HTTP endpoint.

## 5. Caching and deduplication

| Cache | Key | TTL | Notes |
|---|---|---|---|
| Converted Bedrock skin | `(xuid, skin-hash)`; skin hash from the returned texture URL/hash | 24 h (memory) + persisted row | same skin is converted/uploaded at most once per instance |
| Pending Grace state | uuid | join-time only | no DB writes |
| Negative (Global API empty) | xuid | 5 min | prevents hammering the endpoint |

If the same texture value is already in `ys_skin_textures`, we link to it
(`YS` content-addressing) instead of storing a duplicate payload.

## 6. Persistence and cross-server behaviour

- A Bedrock skin that was converted is stored with `source_type=BEDROCK` and
  `owner_name` = the Bedrock gamertag when known, `owner_uuid` = the Floodgate UUID.
- Join-sync on other backends applies it like any other selection (revision model).
- Floodgate UUID changes (config changes, XUID reuse) break identity by design —
  documented in docs/floodgate.md.

## 7. Installation configurations supported

| Topology | Geyser | Floodgate | YuhaSkins Paper (backend) | YuhaSkins Velocity | Result |
|---|---|---|---|---|---|
| Proxy network (typical) | Velocity plugin | proxy plugin (+ optional backend API) | required | required for cross-server | T0/T1 works; T1 needs backend access to api.geysermc.org |
| Proxy network, YuhaSkins only on backend | Velocity plugin | proxy plugin | required | absent | T0 works (skin arrives via profile); T1 works; join-sync still correct per backend |
| Standalone Paper + Geyser+Floodgate in proxy | — | — | required | — | T0/T1 as above |
| No Geyser/Floodgate | — | — | required | optional | plugin fully functional, no Bedrock code paths (hooks are lazily absent) |

## 8. Verification

- Automated: unit tests for XUID parsing, Global API response parsing (stub HTTP),
  grace-period state machine, dedupe cache; CI smoke with Floodgate/Geyser present
  is advisory (compose network), since real Bedrock clients cannot be automated.
- Manual (before release): join with a Bedrock account on a Geyser+Floodgate
  network and confirm a Java client sees the skin within ~30 s; confirm no duplicate
  uploads (Global API/MineSkin logs); confirm Java players are unaffected when
  Geyser/Floodgate are removed.

## 9. Explicit non-claims

- No Geyser/Floodgate skin *upload* is performed by YuhaSkins in 1.0.0 (T2 is
  documented future work).
- Bedrock **capes** are not converted (Floodgate's Java property carries only the
  skin; Java capes come from the Mojang profile).
- Persona/4D/custom geometry skins cannot be represented in Java and are out of
  scope (same limitation as Geyser/BedrockSkinRestorer).
- Floodgate's `SkinApplyEvent` semantics (default cancel for linked players when
  the provider is external) are respected: we never force-apply over a linked Java
  account's own skin unless the player explicitly selected a skin via YuhaSkins.
