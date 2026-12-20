# Packet System

YuhaSkins mutates player profiles with the **Paper `PlayerProfile` API** and uses
**PacketEvents 2.15.1** (bundled) only to verify and, if necessary, correct the
client-side refresh.

## Apply path (platform API first)

Runs on the player's entity scheduler (Folia-safe):

```java
PlayerProfile profile = player.getPlayerProfile();
profile.removeProperty("textures");                       // keep all other properties
profile.setProperty(new ProfileProperty("textures", value, signature));
player.setPlayerProfile(profile);                         // Paper re-sends player info to viewers
player.sendHealthUpdate();
```

This is the modern approach also used by SkinsRestorer. No NMS, no per-version
mapping modules.

## PacketEvents usage

PacketEvents is bundled because it is not on Maven Central (Paper's `libraries:`
cannot fetch it) and the plugin works with zero manual installs. It can be disabled
with `integrations.packetevents.enabled: false`.

`PacketEventsBridge`:
1. On `auto` (default): before the profile mutation it adds the player to a pending
   set and registers a single read-only `MONITOR` listener for
   `PLAYER_INFO_UPDATE`. The listener checks whether any pending UUID appears in the
   sent packet (hash-set removal, O(1), no I/O, no logging, no allocations beyond the
   wrapper read).
2. After `verify-after-ticks` (default 10 ticks): if the player is still pending (no
   `PLAYER_INFO_UPDATE` observed), it runs a **corrective refresh** — re-applies the
   profile and hides/shows the player for every other online viewer, then
   `sendHealthUpdate()`.
3. The listener is unregistered as soon as the pending set is empty, so an idle
   server has **no active packet listener**.
4. `packets` mode: always run the corrective refresh right after the profile mutation.
5. `api` / `none` modes: no PacketEvents tracking or listeners at all.

## Compatibility observations from smoke tests

| Paper | PacketEvents initialises | Notes |
|---|---|---|
| 1.21.11 | yes | `packetevents=true`, bundled 2.15.1 |
| 26.4.1 | yes | `packetevents=true` |
| 1.21.6 | no (graceful) | PE 2.15.1 needs Adventure classes (`ObjectContents`) newer than the server provides; YuhaSkins logs a warning and continues with the Paper API path |

Rule of thumb: on servers with an older Adventure than PE 2.15.1 targets, run with
`general.skin-refresh.mode: api` (or leave `auto`: the fallback is automatic).

## Folia correctness

The corrective refresh schedules every viewer's `hidePlayer`/`showPlayer` share on
that viewer's **entity scheduler** (never cross-region direct access), and
`yuhaskins:sync` packet sends hop to the target player's entity scheduler instead of
running on async completion threads.

## What YuhaSkins does NOT do

- No packet interception for chat, tab list or spawn packets.
- No client-side faking: every skin is a real validated property on the profile.
- No listener stays registered for features other than a bounded refresh window.

## Verification status

- Listener lifecycle and bridge state are unit-testable in isolation; end-to-end
  visibility of the refresh requires a real client (manual acceptance step).
- PacketEvents loaded successfully on Paper 1.21.11 and 26.4.1 (smoke logs).
