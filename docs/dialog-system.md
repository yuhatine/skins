# Dialog System (Paper 1.21.7+ / 26.x)

YuhaSkins uses Paper's [Dialog API](https://docs.papermc.io/paper/dev/dialogs/) for
the URL and username inputs whenever the running server provides it.

- Minecraft 1.21.6 introduced dialogs; **Paper's developer API shipped in 1.21.7**.
- What YuhaSkins builds: `Dialog.create(...)` with a `DialogBase` containing a single
  `DialogInput.text("input", label)` and a confirmation `DialogType` whose buttons use
  `DialogAction.customClick(Key.key("yuhaskins", "input"))`.
- Shown with `player.showDialog(dialog)`; responses arrive in
  `PlayerCustomClickEvent` (`getDialogResponseView().getText("input")`), handled on
  the main thread, then validated and processed asynchronously.

## Version gating

`DialogSupport.isAvailable()` probes the required classes with `Class.forName(name,
false, loader)` **from a class that references no `io.papermc.paper.*` types**. Only
when every class is present does YuhaSkins touch `DialogInputProvider` /
`DialogInputListener` (which import the Dialog API). Verified behaviour:

- Paper 1.21.1 / 1.21.6: `dialogs=false` in the enable log; no `NoClassDefFoundError`;
  Anvil fallback is used.
- Paper 1.21.11 and 26.4.1: `dialogs=true` in the enable log.

## Configuration

`config.yml` → `general.input.dialog`:

| Value | Behaviour |
|---|---|
| `auto` (default) | Dialog when available, otherwise the anvil fallback |
| `dialog` | Dialog when available, otherwise fallback if `anvil-fallback: true` |
| `anvil` | Always use the anvil GUI |

Input titles and labels come from `i18n/<lang>.yml` (`messages.input.url.*`,
`messages.input.username.*`, `messages.input.confirm`, `messages.input.cancel`).

## Validation and processing

Both input paths call `InputService.submit(player, type, text)`: empty input is
rejected immediately; otherwise `SkinService.applyUrl` / `applyUsername` validates the
input, enforces one in-flight request per player, performs the async lookup and
applies the result on the player's entity scheduler. Errors are mapped to localized
messages through `Failures`.

## Known limitations

- No paginated dialog UI is built; longer interactions stay in chest menus.
- Dialog interactions themselves cannot be automated headlessly; the class gating is
  verified by smoke tests on 1.21.6 / 1.21.11 / 26.4.1, while the visual dialog
  requires a manual client check (see `plans/testing-plan.md`).
