# GUI Design — YuhaSkins

All GUIs are chest menus built with the Paper/Bukkit inventory API and a custom
`InventoryHolder` (`YuhaInventory`, carrying menu type + state + actor UUID).
Inventory titles are Adventure `Component`s (MiniMessage formatted).

## 1. Main menu (`/skin`, 27 slots = 3 rows)

Default layout (all slots, materials, names, lore, custom model data and textures
configurable in `gui.yml`):

```text
slot:  0  1  2  3  4  5  6  7  8
       .  .  .  .  .  .  .  .  .
slot:  9 10 11 12 13 14 15 16 17
       .  .  . [1] . [2] . [3] .
slot: 18 19 20 21 22 23 24 25 26
       .  .  .  . [i] .  .  .  .
```

| Slot | id | Default icon | Opens |
|---|---|---|---|
| 11 | `url` | `PAPER` (custom model data optional) | URL input dialog / anvil |
| 13 | `username` | `PLAYER_HEAD` (Steve texture) | Username input dialog / anvil |
| 15 | `library` | `CHEST` | Saved skin library (large chest) |
| 22 | `info` | `PLAYER_HEAD` (actor's own head) | Current selection info / reset button |

Clicking an option whose permission is missing sends `no-permission`. Every click is
handled by slot id from the current menu definition (never by item type), and
cancelled, so items cannot be taken. Menu items carry no persistent data that can be
forged; the inventory holder is authoritative.

## 2. Saved skin library (54 slots = 6 rows, Large Chest)

```text
row 0:  [entries 1..7]
row 1:  [entries 8..14]
row 2:  [entries 15..21]
row 3:  [entries 22..28]
row 4:  [entries 29..35]
row 5:  [prev] [indicator] . . . [info] . [next] [close]
```

- Page size default **28** (7×4), configurable (`library.page-size`, max 45).
- Each entry: `PLAYER_HEAD` whose `PlayerProfile` carries the stored signed texture
  property (no network lookup — `PlayerProfile` built with `setProperty("textures",
  value, signature)` and applied via `ItemMeta.setPlayerProfile`), display name =
  entry name, lore = source/owner/date/visibility, click = select & apply (async).
- Shift-right-click (configurable) on own entry = delete with a confirmation menu
  (no chat typing). Unauthorized deletion is impossible: the handler re-checks
  ownership on the server for the clicked slot's entry id from the snapshot bound
  to that menu instance.
- `prev` / `next`: disabled (glass pane) when not applicable; page index clamped to
  `[0, maxPage]`; empty library shows a single info item ("no saved skins") and both
  arrows disabled.
- Page state lives in the menu instance (`page`, `snapshotVersion`). Entry clicks
  validate the clicked slot against the *current* snapshot; if the snapshot changed
  since the menu was rendered (e.g. an entry was deleted in another window), the
  click is ignored and the menu is redrawn. No out-of-range access is possible
  because every lookup goes through `snapshot.entryAt(slot)`.
- Data loading: opening the library triggers one async DB query for `(player, page,
  pageSize)` returning items + total count; the menu is opened immediately with a
  loading state (if the query is not done in ≤ 150 ms, items are filled when the
  future completes and the player still has the same menu open). No full-library
  loads, no synchronous queries, no texture downloads (heads render from the signed
  texture property already stored).
- Player quits / closes inventory → pending callback checks `player.isOnline()` and
  the open inventory holder identity before touching the inventory.

## 3. Confirm menu (27 slots)

Used for delete confirmation and "reset skin" confirmation: `confirm` (green) and
`cancel` (red) items; only the exact menu instance and actor can confirm. Closing
the menu cancels.

## 4. Input dialogs (not inventories)

- **Dialog API** (Paper 1.21.7+): `Dialog.create(...)` with a `TextDialogInput`
  (key `input`), title/body from `gui.yml`, confirm/cancel buttons; response via
  `DialogResponseView.getText("input")`, then validated and processed async.
- **Anvil fallback** (Paper 1.21–1.21.6, or when Dialog is disabled in config):
  custom `InventoryHolder` anvil menu with a renamed paper item as placeholder text.
  The anvil's `PrepareAnvilEvent` result slot is intercepted, the menu is never
  allowed to produce a takeable item (click cancelled, cursor restored), and the
  original item is restored on close/quit to prevent item loss or duplication. Text
  is read from `view.getRenameText()` on result-slot click, the inventory is closed,
  then the same validation + async pipeline as the dialog path runs.
- Both paths call the same `InputHandler.handle(actor, InputType, rawText)`.
- Coalescing: while a request for the actor is pending, the GUI shows a "processing"
  item / message and duplicate submissions are rejected (`request-in-progress`).

## 5. Rendering / text pipeline

`TextRenderer` (common, platform-independent) parses a config string in this order:

1. PlaceholderAPI placeholders (`%yuhaskins_...%`, any registered expansion) if PAPI
   is present — substituted first, after permission-safe resolution.
2. If the string contains MiniMessage tags (`<...>` with a known tag pattern) →
   `MiniMessage.miniMessage().deserialize(...)`.
3. Else convert legacy formatting: `&`/`§` color/format codes and `&#RRGGBB` /
   `&#RRGGBB`-style hex → `LegacyComponentSerializer` with hex support.
4. Mixed strings (legacy codes inside MiniMessage) are handled by converting legacy
   sequences to MiniMessage tags before parsing; literal `<` text that is not a
   valid MiniMessage tag is escaped/preserved by a pre-pass so player-supplied or
   config text is never swallowed. (Detailed edge cases covered by unit tests.)

Prefix: `i18n/<lang>.yml` `prefix` is always rendered as-is (no smallcaps
transformation is applied to the prefix; `smallcaps` is a separate optional
transform applied only to explicitly marked message bodies, e.g. a `<smallcaps>`
MiniMessage tag supplied by the pack author).

Item building supports: display name, lore (list), material (validated against
`Material.matchMaterial` with fallback), custom model data (`ItemMeta.setCustomModelData`
where available), player-head texture (value+signature), enchant glint, item flags,
amount. Unknown materials log a warning once and fall back to the default.

## 6. Configurability (`gui.yml`)

Every menu is described declaratively: `title`, `size`, list of `items` with `slot`
(or `slots`), `material`, `texture` (optional value/signature or `%player%`),
`custom-model-data`, `name`, `lore`, `action` (`open:url`, `open:username`,
`open:library`, `run:<subcommand>`, `none`), `permission`. Layout validation runs at
load time: out-of-range slots, duplicate slots, unknown actions or materials produce
a clear error and the default layout is used for that menu.
