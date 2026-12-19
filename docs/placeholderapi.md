# PlaceholderAPI

Optional soft dependency (`me.clip:placeholderapi:2.12.3`, compile-only). The
expansion is registered internally when PlaceholderAPI is installed and
`integrations.placeholderapi.enabled` is true; nothing breaks without it.

| Placeholder | Value |
|---|---|
| `%yuhaskins_player_skin%` | Current source label: `mojang`, `mineskin`, `library`, `bedrock`, `admin`, or `none` |
| `%yuhaskins_player_skin_source%` | Source enum name (`MOJANG`, `MINESKIN_URL`, `LIBRARY`, `BEDROCK`, `ADMIN`) or `NONE` |
| `%yuhaskins_skin_name%` | Source value of the current selection (username, URL label, or library entry name) |
| `%yuhaskins_skin_owner%` | Same source value (owner/username for Mojang skins) |
| `%yuhaskins_skin_model%` | `CLASSIC` or `SLIM` |
| `%yuhaskins_skin_revision%` | Selection revision, `0` when none |
| `%yuhaskins_saved_skins%` | Number of saved library entries (session-cached count) |

Behaviour notes:
- Placeholders read from in-memory/session state only; they never trigger HTTP or
  database queries during placeholder resolution.
- `saved_skins` comes from a per-session counter refreshed when the player joins,
  changes skin, saves or deletes. Immediately after a restart it may read `0` until
  the player's first sync completes.
- Unknown parameters return an empty string (PlaceholderAPI convention).
- The expansion declares `persist() = true` so `/papi reload` does not unregister it.
