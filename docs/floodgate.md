# Floodgate

Floodgate lets Bedrock players join Java servers through Geyser. YuhaSkins treats it
as an **optional soft dependency**.

## What YuhaSkins uses

- `org.geysermc.floodgate:api:2.2.5-SNAPSHOT` (compile-only).
- Detection: `FloodgateApi.getInstance().isFloodgatePlayer(uuid)` (covers linked
  accounts; the format-only `isFloodgateId` is not used for behaviour).
- Metadata: `FloodgatePlayer.getXuid()`, `getUsername()`.
- Nothing else: YuhaSkins does not register Floodgate forms, does not listen to
  internal classes and does not modify Floodgate's skin pipeline.

## Behaviour on the plugin

1. On join, if the player is a Floodgate player and `bedrock.global-api.enabled` is
   on, YuhaSkins schedules a check after the grace period.
2. If a `textures` property already exists on the profile (Floodgate/Geyser applied
   it), YuhaSkins leaves it alone.
3. Otherwise it optionally queries the GeyserMC Global API (see
   [bedrock-integration.md](bedrock-integration.md)) and applies the result.

## Network deployment

Floodgate runs on the **proxy** in a typical Velocity setup. YuhaSkins' Floodgate
detection on a backend only works when Floodgate's backend API is enabled:
`send-floodgate-data: true` on the proxy Floodgate and a shared `key.pem`.
Without it, backend-side Bedrock detection is simply unavailable; Java functionality
is unaffected.

## Absence

If Floodgate is not installed, all Bedrock code paths are skipped (lazily loaded
hooks, `Class.forName` gated) and the plugin behaves exactly as on a Java-only
server — verified by the smoke tests, which run without Floodgate.
