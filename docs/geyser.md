# Geyser

Geyser translates the Java protocol for Bedrock clients and, together with Floodgate,
converts Bedrock skins to Java-compatible signed texture properties.

## What YuhaSkins uses

- `org.geysermc.geyser:api:2.12.2-SNAPSHOT` (compile-only).
- `GeyserApi.api().isBedrockPlayer(uuid)` for identity metadata only.
- Geyser's `SessionSkinApplyEvent` (which exposes Bedrock PNG bytes) is **not** used:
  it runs inside Geyser's own session, not in a normal plugin context, and the
  converted Java property is already delivered through Floodgate.

## Global API fallback (Tier 1)

`GET https://api.geysermc.org/v2/skin/<xuid>` returns the most recently converted
skin. YuhaSkins accepts it only when:

- the response contains a `value`/`signature` pair (nested under the common shapes),
- the value validates as a `textures` property with an allowed texture host.

Failures are cached negatively for 5 minutes. Disable with
`bedrock.global-api.enabled: false`.

## Deployment notes

Geyser normally runs as a Velocity plugin (`Geyser-Velocity`), with Floodgate on the
proxy and (optionally) Floodgate on the backends. YuhaSkins never depends on Geyser
internals: absent Geyser, absent API classes, or a failed API call only disable the
optional lookup.

## Limits

Skin updates are not pushed mid-session by Geyser's uploader (it runs once per
login); a Bedrock player who changes their skin mid-session keeps the previous skin
until they rejoin — the same limitation BedrockSkinRestorer documents.
