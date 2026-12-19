# Permissions

Defaults are declared in `plugin.yml`; `permissions.yml` is a reference copy for
administrators (editing it does not change permissions — use a permission plugin such
as LuckPerms).

| Node | Default | Description |
|---|---|---|
| `yuhaskins.use` | true | Base access; parent of `gui`, `skin.url`, `skin.username`, `skin.clear`, `skin.update`, `library` |
| `yuhaskins.gui` | true | Open the main menu |
| `yuhaskins.skin.url` | true | Apply skins from URLs |
| `yuhaskins.skin.username` | true | Apply skins from premium usernames |
| `yuhaskins.skin.clear` | true | Clear the selection |
| `yuhaskins.skin.update` | true | Re-fetch and re-apply the current skin |
| `yuhaskins.library` | true | Open/search the saved library (parent of `library.save`, `library.delete`) |
| `yuhaskins.library.save` | true | Save skins |
| `yuhaskins.library.delete` | true | Delete own library entries |
| `yuhaskins.library.public` | false | Reserved for public library entries (UI toggle not exposed in 1.0.0) |
| `yuhaskins.admin` | op | Parent of all admin nodes |
| `yuhaskins.admin.reload` | op | `/skin admin reload` |
| `yuhaskins.admin.cache` | op | `/skin admin cache clear` |
| `yuhaskins.admin.database` | op | `/skin admin database status` |
| `yuhaskins.admin.others` | op | Change/inspect other players |
| `yuhaskins.admin.bypass.cooldown` | op | Ignore request cooldowns |
| `yuhaskins.admin.bypass.library-limit` | op | Ignore `general.library.max-entries-per-player` |

Ownership rules are enforced in code in addition to permissions: library queries are
always scoped to the acting player's UUID, GUI clicks are validated against the open
menu instance, and the `yuhaskins:sync` plugin channel only accepts messages that
target the sending player.

The proxy command uses `yuhaskins.use` and `yuhaskins.admin.reload`.
