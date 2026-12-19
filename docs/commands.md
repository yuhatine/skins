# Commands

Root command: `/yuhaskin` with aliases `/yuhaskins`, `/yuhaskinmenu` and `/skin`.
Because Paper namespaces commands by plugin name, the fully qualified forms are
`/yuhaskins:yuhaskin` and `/yuhaskins:skin` (the `/yuhaskin:skin` spelling from the
design brief is not a valid Bukkit namespace; use `/yuhaskins:skin` when another
plugin owns `/skin`).

`/skin` with no arguments opens the main GUI (players) or prints help (console).

| Command | Permission | Description |
|---|---|---|
| `/skin help` | `yuhaskins.use` | Command overview |
| `/skin set <username>` | `yuhaskins.skin.username` | Apply the premium skin of a Mojang username |
| `/skin url <url>` | `yuhaskins.skin.url` | Generate and apply a skin from an `https` image URL (MineSkin) |
| `/skin clear` / `/skin reset` | `yuhaskins.skin.clear` | Clear your YuhaSkins selection |
| `/skin update` | `yuhaskins.skin.update` | Bypass caches and re-fetch/re-apply your current source |
| `/skin search <name>` | `yuhaskins.library` | Search your saved skins (chat list) |
| `/skin library` | `yuhaskins.library` | Open the saved-skin library GUI |
| `/skin save <name>` | `yuhaskins.library.save` | Save your current skin to your library |
| `/skin delete <name>` | `yuhaskins.library.delete` | Delete one of your own library entries |
| `/skin info` | `yuhaskins.use` | Show your current skin source, model and revision |
| `/skin admin reload` | `yuhaskins.admin.reload` | Reload configuration and messages |
| `/skin admin cache clear` | `yuhaskins.admin.cache` | Clear all in-memory caches |
| `/skin admin database status` | `yuhaskins.admin.database` | Backend, availability, schema version, pool usage, latency |
| `/skin admin set <player> <username>` | `yuhaskins.admin.others` | Set an online player's skin by username |
| `/skin admin set <player> url <url>` | `yuhaskins.admin.others` | Set an online player's skin by URL |
| `/skin admin reset <player>` | `yuhaskins.admin.others` | Clear an online player's selection |
| `/skin admin library view <player>` | `yuhaskins.admin.others` | List a known player's saved skins |
| `/skin admin library delete <player> <name>` | `yuhaskins.admin.others` | Delete an entry from a known player's library |

Notes:
- Player-only commands print a clear message when used from the console.
- One external request per player may be in flight; a second request fails fast with
  "your previous request is still running".
- Tab completion covers subcommands, admin actions, online player names and `url`.
- Admin target commands require the target to be online for skin changes; library
  commands require the target to be known to the server (online or player data cached).

## Velocity commands

| Command | Permission | Description |
|---|---|---|
| `/yuhaskins [status]` (alias `/ysv`) | `yuhaskins.use` | Proxy storage status |
| `/yuhaskins reload` | `yuhaskins.admin.reload` | Reload proxy configuration |
