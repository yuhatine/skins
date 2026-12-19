# Saved Skin Library

Every player has a private library of skins they can re-apply at any time.

## Using it

- `/skin library` or the *Saved Skins* item in the main menu opens a 54-slot chest
  with the newest entries first and pagination (default 28 entries per page).
- **Left-click** an entry to apply it (`/skin save` stores the currently selected
  skin with a name you choose).
- **Shift-right-click** one of your entries to delete it (confirmation menu).
- `/skin save <name>` — name: 1–24 characters, unique per player.
- `/skin delete <name>` — deletes one of your own entries.
- `/skin search <name>` — case-insensitive substring search in chat.
- Library size is capped by `general.library.page-size` (display) and
  `general.library.max-entries-per-player` (default 100, bypass with
  `yuhaskins.admin.bypass.library-limit`).

## Data model

```
ys_library (id, player_uuid, skin_id, display_name, visibility, created_at)
   └── ys_skins (id, texture_id, name, source_type, source_value, ...)
           └── ys_skin_textures (id, texture_value, texture_signature, texture_hash, ...)
```

- Entries reference a skin record, which references one content-addressed texture
  payload. Saving the same texture for 50 players stores the payload once.
- Uniqueness: `(player_uuid, display_name)`.
- Ownership: every library query is scoped by `player_uuid`; deleting or reading
  another player's entry is impossible through commands or GUI.
- Deleting an entry removes only the library row; a player's current selection is not
  affected.

## Heads and offline players

Entry heads are built by setting the stored signed `textures` property directly on a
`PlayerProfile` attached to the skull meta. No Mojang lookup or texture download
happens when rendering the menu, and the head renders correctly even if the original
player never joins again.

## Pagination guarantees

Covered by `SkinRepositoryContractTest.libraryPagesAreBoundedAndOrdered` (SQLite and,
in CI with Docker, MySQL/PostgreSQL):
empty library (totalPages = 1), page clamping for out-of-range requests, partial last
page, no duplicated or skipped entries across pages, per-player isolation.

## Visibility

The schema has a `visibility` column and `yuhaskins.library.public` exists, but public
sharing UI/commands are **not exposed in 1.0.0** (documented as future work).
