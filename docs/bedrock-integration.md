# Bedrock Skin Integration

Goal: Java players see Bedrock (Geyser/Floodgate) players' skins, with zero impact
when Floodgate/Geyser are absent.

## Design: consume first, look up second, never upload

| Tier | Trigger | Behaviour | Status |
|---|---|---|---|
| 0 — consume | Floodgate/Geyser already provided a signed `textures` property | Do nothing (their pipeline owns conversion/signing) | implemented |
| 1 — Global API lookup | Floodgate player joins, **no** `textures` property after `grace-period-seconds`, `bedrock.global-api.enabled: true` | `GET https://api.geysermc.org/v2/skin/<xuid>` → validate → persist as `source_type=BEDROCK` → apply | implemented (optional) |
| 2 — self-conversion | never in 1.0.0 | convert/upload via MineSkin | not built (documented future work) |

YuhaSkins **never uploads skin data**; Geyser's own uploader already signs Bedrock
skins (internally via MineSkin) and Floodgate applies the property itself.

## Grace period and races

Geyser uploads the real skin asynchronously after the player has spawned (retrying
up to 10×500 ms), so YuhaSkins waits `bedrock.grace-period-seconds` (default 10) on
the player's entity scheduler before deciding anything. The lookup is single-flight
per XUID and negative results are cached for 5 minutes.

## Identity

- Floodgate UUIDs are `00000000-0000-0000-<xuid hex>` (`new UUID(0, xuid)`).
  They are stored like any other UUID; identity is per-XUID and stable unless the
  server changes Floodgate's UUID configuration (documented).
- The library selection of a Bedrock player (rare) is respected: if they have an
  explicit YuhaSkins selection, the fallback lookup does not apply a skin on top.

## What is not covered

- Bedrock **capes** (Floodgate's Java property carries only the skin).
- Persona / 4D / custom geometry skins (cannot be represented in Java).
- Verification requires a real Bedrock client; automated CI coverage is limited to
  the graceful-degradation path (plugin runs identically with Floodgate absent).

See also [floodgate.md](floodgate.md) and [geyser.md](geyser.md).
