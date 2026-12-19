# Command & Permission Design — YuhaSkins

## 1. Command entry points

| Command | Aliases | Who | Purpose |
|---|---|---|---|
| `/yuhaskin` | `/skin`, `/yuhaskins` | players | Opens main GUI (or runs subcommand) |
| `/yuhaskin:skin` | — | paper namespaced form | Same command, namespaced to avoid clashes with other plugins' `/skin` |
| `/skin` | — | players/console | Alias, disabled by config if another plugin owns `/skin` |

Registration: Paper Lifecycle API (`Commands` via `LifecycleEvents.COMMANDS`) or
`plugin.yml` commands + `TabExecutor`. `plugin.yml` keeps the alias so
`/yuhaskin:skin` works; conflicts are resolved by Paper's plugin-name namespacing.
On Velocity the root command is `/yuhaskin` (Velocity has no aliases in the same
way; `/skin` is a separate `@Plugin` command if enabled in config), plus admin
subcommands.

## 2. Syntax

```text
/skin                                  open main GUI (player only; console gets help)
/skin help [page]                      command overview
/skin set <username>                   apply a premium (Mojang) user's skin to yourself
/skin url <url>                        apply a skin generated from an allowed image URL
/skin clear                            clear your YuhaSkins selection (revert to own skin)
/skin reset                            alias of clear, also drops cached session skin
/skin update                           re-fetch your current source (username) and re-apply
/skin search <name>                    search saved/public skin entries by name (chat list, clickable)
/skin library                          open saved skin library GUI
/skin save <name>                      save your currently selected skin to your library
/skin delete <name>                    delete a library entry you own
/skin info                             show your current skin source, revision, storage status
/skin admin reload                     reload configs, messages, gui
/skin admin cache clear               clear in-memory caches
/skin admin database status           show backend, pool stats, schema version, latency
/skin admin set <target> <username>   set another player's skin from a username (online or known player)
/skin admin set <target> url <url>    set another player's skin from a URL
/skin admin reset <target>             clear another player's selection
/skin admin library view <player> [page]  inspect another player's library
/skin admin library delete <player> <name> delete another player's library entry
```

Design notes:

- `/skin set <username>` (1 argument) = self-service. `set <target> <source>` is
  disambiguated by an explicit `admin` subcommand (`/skin admin set <target> ...`)
  instead of overloading `set` with 2-3 arguments — avoids ambiguity between
  "username" and "target" and keeps permission checks trivial.
- Every user command validates the executor is a player where a player is implicit.
  Console: `help`, `admin ...`, `info <player>` only.
- Additional convenience subcommands (`clear`, `reset`, `update`, `search`,
  `save`, `delete`, `info`) all documented with examples in `docs/commands.md`.

### Tab completion

- Level 1: subcommands filtered by permission (`set`, `url`, `clear`, `reset`,
  `update`, `search`, `library`, `save`, `delete`, `info`, `admin`, `help`).
- `url`: no suggestions (or a hint placeholder is not possible in Brigadier; empty list).
- `search`: no network completion — completes nothing or recent names.
- `admin`: `reload`, `cache`, `database`, `set`, `reset`, `library`; `cache` → `clear`;
  `database` → `status`; `set` level 2 → online player names (and cached offline
  names if `has permission`), level 3 → `url`.
- `library delete` level 2 → the player's own cached library names (loaded async,
  never blocking the tab-complete thread; empty if cache is cold).
- Velocity commands use Velocity's `Command` + `Suggest` API with the same grammar.

## 3. Permission hierarchy

Defaults follow the usual Bukkit convention: `op` for admin nodes, `true` for
player-facing nodes.

| Permission | Default | Grants |
|---|---|---|
| `yuhaskins.use` | true | Base use of `/skin` (implies `gui`, `skin.url`, `skin.username`, `library`) |
| `yuhaskins.gui` | true | Open the main GUI |
| `yuhaskins.skin.url` | true | Apply skins from allowed URLs (`/skin url`, GUI option 1) |
| `yuhaskins.skin.username` | true | Apply premium usernames (`/skin set`, GUI option 2) |
| `yuhaskins.skin.clear` | true | `/skin clear`, `/skin reset`, reset button in info |
| `yuhaskins.skin.update` | true | `/skin update` |
| `yuhaskins.library` | true | Open own library, `/skin search` |
| `yuhaskins.library.save` | true | `/skin save` |
| `yuhaskins.library.delete` | true | `/skin delete` (own entries only) |
| `yuhaskins.library.public` | false | Make library entries PUBLIC / view others' PUBLIC entries |
| `yuhaskins.admin` | op | Parent of all admin nodes |
| `yuhaskins.admin.reload` | op | `/skin admin reload` |
| `yuhaskins.admin.cache` | op | `/skin admin cache clear` |
| `yuhaskins.admin.database` | op | `/skin admin database status` |
| `yuhaskins.admin.others` | op | `admin set`, `admin reset`, `admin library ...` |
| `yuhaskins.admin.bypass.cooldown` | op | Ignore per-player request cooldowns |
| `yuhaskins.admin.bypass.library-limit` | op | Ignore per-player library size limit |

Children relationships: `yuhaskins.use` is the parent of `gui`, `skin.url`,
`skin.username`, `library`; `yuhaskins.admin` is the parent of all admin nodes.
All nodes are documented in `permissions.yml` (shipped as documentation and read by
the plugin for defaults) and `docs/permissions.md`.

Authorization rules:

- Ownership is always checked in code (`entry.playerUuid.equals(actor)`), never by
  permission alone.
- Private library entries are only visible/selectable by their owner and admins
  with `yuhaskins.admin.others`; every query filters by owner or visibility.
- GUI clicks are validated against the current menu state and actor identity, so a
  stale inventory cannot be used to delete or select another player's entry.

## 4. Error handling and UX

- All messages come from `i18n/<lang>.yml` (MiniMessage preferred, legacy and hex
  accepted) with a configurable prefix rendered at normal size (smallcaps never
  applied to the prefix).
- Unknown subcommands show usage for the closest match; missing permission shows
  `no-permission` and is rate-limited (no chat spam).
- Network/API failures produce differentiated messages: `invalid-username`,
  `unknown-player`, `invalid-url`, `url-not-allowed`, `rate-limited` (with retry
  seconds when known), `skin-service-unavailable`, `storage-unavailable`,
  `request-in-progress` (duplicate request coalescing feedback), `library-full`.
- Requests are coalesced per player: a second request while one is pending is
  rejected with `request-in-progress` rather than hitting the external API twice.
