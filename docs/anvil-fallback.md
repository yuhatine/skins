# Anvil Fallback (Paper 1.21.0–1.21.6, or when Dialog is disabled)

When the Dialog API is unavailable (Paper 1.21.0–1.21.6) or `general.input.dialog:
anvil` is configured, YuhaSkins uses a safe anvil inventory for text input.

## Behaviour

1. A private anvil inventory is opened with a placeholder paper item.
2. `PrepareAnvilEvent` mirrors the typed rename text into the result slot (display only).
3. **Every** click and drag in the anvil inventory is cancelled — the result slot can
   never be taken, so no item can be duplicated or removed.
4. Clicking the result slot reads `AnvilInventory.getRenameText()` and submits it to
   the same validation + async pipeline as the Dialog path.
5. Closing the inventory cancels the input and drops the pending callback.

## Safety properties

- The placeholder item is created by the plugin (a fresh `PAPER`), never a player item,
  so there is nothing to lose or duplicate.
- Pending callbacks are keyed by player UUID and removed on submit, close, or quit.
- `general.input.anvil-fallback: false` disables the fallback entirely (the player
  then gets the localized "text input is not available" message).

## Verification

- Smoke test on Paper 1.21.6 confirms the plugin enables with `dialogs=false` and the
  anvil provider registered (no exceptions).
- Unit-level handler logic is exercised indirectly through `InputService`; a visual
  anvil interaction check on 1.21.1/1.21.6 is part of the manual acceptance checklist.
