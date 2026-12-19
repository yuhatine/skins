# Configuration

All files live in `plugins/YuhaSkins/` (Paper) or `plugins/yuhaskins/` (Velocity has
a reduced `config.yml`).

| File | Purpose |
|---|---|
| `config.yml` | Behaviour: language, debug, refresh mode, input preference, library limits, MineSkin settings |
| `database.yml` | Backend selection, credentials, pool, table prefix, migrations |
| `cache.yml` | TTLs and maximum sizes for all in-memory caches |
| `gui.yml` | Every menu: titles, sizes, items, materials, textures, lore, actions |
| `integrations.yml` | PlaceholderAPI, PacketEvents, Floodgate, Geyser, Bedrock lookup |
| `permissions.yml` | Reference copy of the permission defaults (does not change permissions) |
| `i18n/<lang>.yml` | Localized messages |

Every text value in `gui.yml` and `i18n/*.yml` accepts MiniMessage, legacy `&`/`§`
codes, `&#RRGGBB` hex colors and PlaceholderAPI placeholders (`%yuhaskins_...%`).

## Reloading

`/skin admin reload` re-reads `config.yml`, `gui.yml`, `i18n/*.yml` and the other
files. Storage settings and cache settings are rebuilt on the next restart (a reload
clears the caches).

## Secrets

Passwords and the MineSkin API key support environment variable substitution:

```yaml
password: "${YUHASKINS_DB_PASSWORD}"
api-key: "${MINESKIN_API_KEY}"
```

Secrets are never written to logs. `LogRedactor` masks `*password*`, `*secret*`,
`*token*`, `*api-key*` values in diagnostic output.

## `config.yml` reference

| Key | Default | Description |
|---|---|---|
| `general.language` | `en_US` | Message bundle in `i18n/<lang>.yml`; missing keys fall back to `en_US` |
| `general.debug` | `false` | Extra diagnostics (never secrets) |
| `general.skin-refresh.mode` | `auto` | `auto` / `api` / `packets` / `none` — see [packet-system.md](packet-system.md) |
| `general.skin-refresh.verify-after-ticks` | `10` | Verification window before the corrective refresh |
| `general.input.dialog` | `auto` | `auto` (Dialog when available, else anvil) / `dialog` / `anvil` |
| `general.input.anvil-fallback` | `true` | Allow the anvil GUI on servers without Dialog API |
| `general.library.page-size` | `28` | Library entries per page (1–45) |
| `general.library.max-entries-per-player` | `100` | Library size cap (bypass: `yuhaskins.admin.bypass.library-limit`) |
| `general.request-cooldown-seconds` | `0` | Extra per-player cooldown between external requests (0 = off) |
| `mineskin.api-key` | `""` | Optional MineSkin API key (`msk_...`); anonymous keys have strict limits |
| `mineskin.base-url` | `https://api.mineskin.org` | MineSkin API base URL |
| `mineskin.request-timeout-seconds` | `120` | Generation time budget (queue + polling) |
| `mineskin.mojang-timeout-seconds` | `8` | Mojang request timeout |

## `cache.yml` reference (minutes / entries)

| Key | Default | Description |
|---|---|---|
| `profile.ttl-minutes` | `360` | Username→UUID and UUID→textures cache TTL |
| `profile.max-size` | `10000` | Maximum cached profiles |
| `url.ttl-minutes` | `1440` | MineSkin result per URL |
| `url.max-size` | `2000` | Maximum cached URLs |
| `selection.ttl-minutes` | `30` | Applied selection per session |
| `selection.max-size` | `5000` | Maximum cached selections |
| `negative-ttl-minutes` | `2` | TTL for "not found" results |

Caches are bounded, time-expiring and coalesce concurrent loads for the same key
(single-flight).

## `integrations.yml` reference

| Key | Default | Description |
|---|---|---|
| `placeholderapi.enabled` | `true` | Register the expansion when PlaceholderAPI is installed |
| `packetevents.enabled` | `true` | Initialise bundled PacketEvents (false = Paper API refresh only) |
| `floodgate.enabled` | `true` | Floodgate hook |
| `geyser.enabled` | `true` | Geyser hook |
| `bedrock.grace-period-seconds` | `10` | Wait for Floodgate's own textures property before the fallback lookup |
| `bedrock.global-api.enabled` | `true` | Allow `GET https://api.geysermc.org/v2/skin/<xuid>` fallback |
| `bedrock.allowed-texture-hosts` | `[]` | Extra hosts accepted for converted Bedrock texture URLs |

## Velocity `config.yml`

`apply-on-login.enabled`, `apply-on-login.timeout-millis`, `sync.enabled` and the
`database` block (same shape as Paper's `database.yml`). See [velocity.md](velocity.md).
