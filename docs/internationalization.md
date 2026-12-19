# Internationalization

Messages live in `plugins/YuhaSkins/i18n/<language>.yml`. Shipped languages:
`en_US` (default) and `id_ID`. Select the language with `general.language` in
`config.yml`.

```yaml
prefix: "<gray>[<aqua>YuhaSkins</aqua>]</gray>"

messages:
  skin-applied: "<green>Your skin has been updated.</green> <dark_gray>({source})</dark_gray>"
  errors:
    invalid-url: "<red>Invalid skin URL.</red> <dark_gray>({error})</dark_gray>"
```

- Formatting: MiniMessage, legacy `&`/`§` codes, `&#RRGGBB` hex and PlaceholderAPI
  placeholders are all supported by the same `TextRenderer` used for GUIs.
- Arguments use `{name}` placeholders (`{source}`, `{error}`, `{seconds}`, `{name}`,
  `{player}`, `{backend}`, `{available}`, `{schema}`, `{active}`, `{idle}`,
  `{latency}`, `{count}`, `{query}`, `{usage}`, `{input}`).
- **Missing keys** fall back to the bundled English message; unknown keys render as
  the key itself (visible, never a crash).
- **Prefix**: `prefix` is rendered as-is and is never passed through the optional
  `<smallcaps>` transform. `<smallcaps>…</smallcaps>` is available for message
  bodies where a pack author wants it.
- Missing language files are copied from the jar on first use; invalid/missing files
  fall back to `en_US`.
- No player-facing text is hardcoded in commands or GUI code: all messages go through
  `Messages`. GUI titles/names/lore come from `gui.yml`.

Files:
- Paper: `i18n/en_US.yml`, `i18n/id_ID.yml` (bundled resources)
- Velocity: status/reload output is plain English in 1.0.0 (no i18n bundle yet;
  documented limitation).
