# Troubleshooting

## The plugin does not load

- Check the Java version: Paper 1.21.x needs Java 21, Paper 26.x needs Java 25,
  Velocity 4.x needs Java 25. A wrong Java version shows
  `UnsupportedClassVersionError`/`requires Java` in the server log.
- Check that the right artifact is on the right platform: `YuhaSkins-Paper-*.jar` on
  Paper/Folia, `YuhaSkins-Velocity-*.jar` on Velocity.

## `Storage is unavailable` at startup

- SQLite: the path is resolved inside `plugins/YuhaSkins/`; the log line includes the
  resolved path and the SQLite error (`SQLITE_CANTOPEN`, permissions, …).
- MySQL/PostgreSQL: verify host/port/database/user/password and that the database
  exists. Password may be read from `${ENV_VAR}` — an unset variable becomes an empty
  string.
- Run `/skin admin database status` — `available: false` means storage features are
  disabled while the rest of the plugin keeps working.
- MySQL 8 with `useSSL=false` may need `allowPublicKeyRetrieval=true` in `properties`.

## Skins do not change for the player or for others

1. Check the enable log line: `YuhaSkins enabled (folia=…, dialogs=…, packetevents=…, …)`.
2. Try `general.skin-refresh.mode: packets` in `config.yml` and `/skin admin reload`
   (forces the corrective refresh). If that fixes it, keep the mode and report the
   server version.
3. On Paper versions older than 1.21.11, bundled PacketEvents may not initialise
   (log: `PacketEvents could not be initialised … ObjectContents`); the plugin then
   uses the Paper API only. `mode: packets` still works because it uses the platform
   API, not PacketEvents.
4. Some clients/launchers in offline mode ignore server-sent textures at login; this
   is a known client/launcher limitation (the same one SkinsRestorer documents).

## MineSkin errors

| Message | Cause |
|---|---|
| `Too many requests — try again in Ns` | Anonymous or key rate limit; configure `mineskin.api-key` or wait |
| `That image is not a valid skin` | Not a PNG 64×64/64×32, too large, or URL does not answer HEAD with `image/png` |
| `That URL is not allowed` | Blocked scheme/host/private address, or MineSkin `blocked_url_host` |
| `The skin service is temporarily unavailable` | MineSkin has no account available, generation failed, or the API key is invalid |

## PlaceholderAPI placeholders are empty

- PlaceholderAPI must be installed and enabled; the expansion registers on enable
  (requires a restart after installing PlaceholderAPI, not just `/papi reload`).
- `%yuhaskins_saved_skins%` is a session-cached counter; it becomes accurate after the
  player's join sync or first save.

## Velocity network: skin is not applied on the proxy

- The proxy must use the same database and `table-prefix` as the backends.
- Proxy config lives in `plugins/yuhaskins/config.yml` (Velocity data directory).
- Check `/yuhaskins status` on the proxy console.
- Even when the proxy lookup fails or times out, the backend join-sync applies the
  selection; if that also fails, check the backend's database configuration.

## `/skin: command not found` on a network

Paper namespaces the command as `/yuhaskins:skin`. Use `/yuhaskins:skin` or `/skin`
when no other plugin owns `/skin`.

## Bedrock skins are not visible to Java players

- Floodgate/Geyser already convert Bedrock skins; verify they work without YuhaSkins
  first (Floodgate skin uploading enabled, server can reach `api.geysermc.org`).
- Check the enable log for `floodgate=…` and `geyser=…`.
- The optional fallback needs `bedrock.global-api.enabled: true` and waits
  `grace-period-seconds`.

## Folia

- Ensure `folia-supported: true` is present in `plugin.yml` (it is shipped that way).
- If you see `IllegalStateException: Thread … failed main thread check`, capture the
  stack trace and report it — all player work should go through the entity scheduler.
