# GUI System

All menus are chest inventories built with the Paper inventory API and a custom
`InventoryHolder` (`MenuHolder`) that carries the authoritative menu state (type,
owner UUID, page, entry snapshot, slot→action map). Every click inside a YuhaSkins
inventory is cancelled first, so items can never be taken, moved or duplicated.

## Main menu (27 slots)

Default layout (all configurable in `gui.yml` → `menus.main`):

| Slot | Action | Default item |
|---|---|---|
| 11 | `url` — open URL input | `PAPER` |
| 13 | `username` — open username input | `PLAYER_HEAD` (your own head) |
| 15 | `library` — open saved skins | `CHEST` |
| 22 | `info` — show current skin in chat | `PLAYER_HEAD` (your own head) |

Empty slots are filled with a configurable filler pane. Each option checks its
permission before opening anything.

## Saved skin library (54 slots)

- Entries occupy slots `0 .. entry-slots-1` (default 28 entries: rows 0–3).
- Navigation row: `prev` (45), `info` (49), `next` (52), `close` (53) — configurable.
- Entry head: a `PLAYER_HEAD` whose profile carries the stored signed `textures`
  property, so the correct skin renders even when the original player is offline and
  without any network request.
- Entry name and lore come from `gui.yml` (`menus.library.item.*`) with `{name}`,
  `{source}`, `{owner}`, `{date}`. User-provided values are escaped before rendering
  (no MiniMessage/legacy-code injection).
- **Left-click**: applies the entry (async, then closes the menu).
- **Shift-right-click** (own entries): opens a confirmation menu.
- Pagination: page index is clamped (`0 .. totalPages-1`), out-of-range requests show
  the last page, an empty library shows a single info item, navigation buttons are
  rendered from the same snapshot the click handler validates against.
- Data is loaded asynchronously per page (one `COUNT` + one `LIMIT/OFFSET` query);
  the menu opens when the page arrives. No full-library loads, no synchronous queries.

## Confirmation menu (27 slots)

Used for deleting library entries and clearing the selection. Only the exact menu
instance (holder) can confirm; closing the inventory cancels.

## Text rendering

`TextRenderer` implements one pipeline for every config string:
1. PlaceholderAPI placeholders are resolved by the platform.
2. `&#RRGGBB` and Bungee `§x§r§r§g§g§b§b` hex are normalized to `<#RRGGBB>`.
3. Legacy `&`/`§` codes are converted to MiniMessage tags.
4. `<smallcaps>…</smallcaps>` is converted to Unicode small caps (never applied to the
   plugin prefix).
5. Recognized MiniMessage tags are parsed with MiniMessage; unknown `<…>` text is
   escaped so literal text survives (`Reach <3 this` renders unchanged).
6. Strings without MiniMessage tags fall back to legacy parsing and then plain text.

`TextRenderer` is covered by unit tests (`TextRendererTest`).

## `gui.yml` structure

```yaml
menus:
  main:
    title: "<gradient:#00FFFF:#1E90FF><bold>YuhaSkins</bold></gradient>"
    size: 27
    filler: { enabled: true, material: GRAY_STAINED_GLASS_PANE, name: " " }
    items:
      url:
        slot: 11
        material: PAPER
        name: "<yellow>Change Skin (URL)</yellow>"
        lore: ["<gray>...</gray>"]
        action: url            # url | username | library | info
  library:
    size: 54
    entry-slots: 28
    item:
      name: "<yellow>{name}</yellow>"
      lore: ["<gray>Source: {source}</gray>"]
    items:
      prev: { slot: 45, material: ARROW, name: "<yellow>« Previous Page</yellow>" }
      next: { slot: 52, material: ARROW, name: "<yellow>Next Page »</yellow>" }
      info: { slot: 49, material: BOOK, name: "<aqua>Your Library</aqua>" }
      close: { slot: 53, material: BARRIER, name: "<red>Close</red>" }
      empty: { material: PAPER, name: "<gray>No saved skins yet</gray>" }
  confirm:
    title: "<red>Are you sure?</red>"
    size: 27
    items:
      confirm: { slot: 11, material: LIME_CONCRETE, name: "<green>Confirm</green>" }
      cancel: { slot: 15, material: RED_CONCRETE, name: "<red>Cancel</red>" }
```

Supported item fields: `slot`, `material` (invalid names fall back to `PAPER`),
`amount`, `name`, `lore`, `custom-model-data`, `texture.value`, `texture.signature`,
`texture.player` (`own-player` or a player name), `action`.
