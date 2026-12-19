# Packet Design — YuhaSkins

Status: design (to be verified empirically in Stage 4/8; final implementation
decisions are documented in `docs/packet-system.md`).

## 1. What the Minecraft client needs to change a skin

A player's visible skin comes from the `textures` profile property attached to
the player's `GameProfile`. Three things must hold for a skin change to be visible
and persistent in a session:

1. **The server's GameProfile must carry the new property** (value + signature).
2. **Every other client must receive a fresh `PLAYER_INFO_UPDATE`** for that
   player (remove + add, or an update entry carrying the new property).
3. **The player themself must rebuild their own player entity** — Vanilla clients
   only re-read their own skin on (re)spawn/login, so the server typically sends a
   `RESPAWN` packet (keeping data) to the changed player, or the client's own
   player info update is applied at the next world load.

## 2. Primary path — Paper `PlayerProfile` API (platform API first)

Verified available in `paper-api 1.21.11` and `26.4.1`:
`Player#getPlayerProfile()`, `Player#setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile)`,
`PlayerProfile#removeProperty/…`, `ProfileProperty("textures", value, signature)`.

Flow (all on the entity scheduler of the target player — Folia-safe):

```text
async: resolve SkinTexture (cache/HTTP/DB)
  └─ entity scheduler(player):
       if offline → drop
       if texture hash == applied hash → no-op
       profile = player.getPlayerProfile()
       profile.removeProperties("textures")          // only textures, keep other props
       profile.setProperty(new ProfileProperty("textures", value, signature))
       player.setPlayerProfile(profile)              // Paper re-sends player info to viewers
       mark applied hash; persist revision already committed async
```

SkinsRestorer's `PaperSkinApplier` (its modern Paper refresher) uses exactly this
sequence plus `player.sendHealthUpdate()`; it does **not** perform manual packet
refreshes on modern Paper. This is the safest, most maintainable path and is our
default.

## 3. Where PacketEvents is required

PacketEvents (`com.github.retrooper:packetevents-spigot:2.15.1` + `packetevents-api`,
**shaded into the platform jar** and initialised by YuhaSkins — it is not on Maven
Central, so Paper's `libraries:` loader cannot fetch it; the external PacketEvents
plugin is not required and `integrations.packetevents.enabled: false` skips it
entirely) is used for **client-side refresh assurance and fallback**, not for the
profile mutation itself:

### 3.1 Refresh verification listener (transient)

After `setPlayerProfile`, a single `PacketListener` (priority `MONITOR`, read-only)
is active for a bounded window only for the players currently being refreshed:

- Observes `WrapperPlayServerPlayerInfoUpdate` (Play.Server.PLAYER_INFO_UPDATE)
  packets sent to the target player and checks, with an O(1) hash-set lookup of
  pending UUIDs, whether the target's entry was re-sent after the apply timestamp.
- Also observes `WrapperPlayServerRespawn` to mark a pending self-respawn as
  delivered.
- If the target's info update is not observed within the configured tick window
  (default 10 ticks), the coordinator (on the entity scheduler) sends a corrective
  refresh through PacketEvents: `WrapperPlayServerPlayerInfoRemove` +
  `WrapperPlayServerPlayerInfoUpdate` (ADD_PLAYER/UPDATE_LISTED with the new
  property) to all current viewers, and `WrapperPlayServerRespawn` (data-keep
  semantics) to the target when the self-entity was not refreshed.
- Listener lifecycle: registered lazily the first time a refresh needs
  verification and **unregistered when the pending set is empty** (or on disable).
  When no skin is being applied the listener is not registered, so the idle hot
  path costs zero.
- Callback rules (enforced by review and tests): no allocation beyond reading the
  wrapper's action/entry data, no logging except at debug with rate limit, no DB,
  no HTTP, no scheduler calls other than completing an already-scheduled task
  marker.

### 3.2 Fallback refresh (forks / API regressions)

Config `skin.refresh.mode`:

| Value | Behaviour |
|---|---|
| `auto` (default) | Paper API first; verify result with the transient listener; corrective PacketEvents refresh only when verification fails or `setPlayerProfile` throws |
| `api` | Paper API only (no listener, no packets) |
| `packets` | Always send the PacketEvents refresh (remove + add player info to viewers, respawn to self) in addition to the profile mutation — for forks/versions where the API path is known to be incomplete |

The corrective refresh sequence mirrors the minimal subset of what SkinsRestorer's
mapping refresher sends (`PlayerInfoRemove` → `PlayerInfoUpdate` ADD_PLAYER;
`Respawn` with all data kept for self) but relies on PacketEvents wrappers instead
of 25 per-version NMS mapping modules.

### 3.3 Velocity module

Velocity's own API (`Player#setGameProfileProperties` / login profile) is used when
it exists in 4.4.1. `packetevents-velocity` is a dependency of the Velocity
artifact only to cover versions where profile properties must be injected at the
packet level at login; a listener is registered only if Stage 6 testing shows the
API is insufficient. Not assumed to be needed.

## 4. Packet-level non-goals

- We do **not** intercept or rewrite outgoing chat, tabs, or spawn packets.
- We do **not** listen for incoming client packets.
- We do **not** use PacketEvents to fake skins client-side; every skin is a real
  signed/validated property on the profile so other plugins (chat, tab, Discord
  bridges) see it.
- No packet listener is ever registered globally for long-lived features.

## 5. Compatibility notes

- PacketEvents 2.15.1 supports Minecraft 26.4 (release notes) and the spigot
  module is documented for Paper/Purpur/Folia.
- Wrapper names/packet types must be read from the version bundled by PacketEvents
  (no NMS imports in our code).
- If PacketEvents fails to initialise (e.g. unsupported server build), YuhaSkins
  logs an error and continues in `api`-style behaviour where possible (apply still
  works via Paper API; self-refresh on affected versions may not) — it never
  crashes the server.

## 6. Verification plan

- Stage 4: on 1.21.1, 1.21.6, 1.21.11, 26.4.1 record whether `setPlayerProfile`
  alone refreshes (a) other viewers and (b) the actor's own view; decide whether
  `auto` needs the corrective respawn on each version; encode results in the
  compatibility matrix and `docs/packet-system.md`.
- Unit tests: coordinator state machine (pending set, timeout, unregister when
  empty), wrapper parsing with PacketEvents test fixtures where possible.
- Smoke: driver plugin triggers a profile mutation and asserts no exceptions and
  listener unregistered after the window (reflection/MBean-free: API exposes
  `isListenerActive()`).
