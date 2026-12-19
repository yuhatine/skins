# Public API

Module `api` (`cv.yuhatine.skins:api`, package `cv.yuhatine.skins.api`) is
platform-neutral and has no implementation dependencies.

## Obtaining the API (Paper)

```java
YuhaSkinsApi api = Bukkit.getServicesManager().load(YuhaSkinsApi.class);
if (api == null) {
    // YuhaSkins not installed
    return;
}
SkinApi skins = api.skins();
skins.resolveUsername("Notch").thenAccept(texture -> {
    // texture.value() / texture.signature() / texture.textureUrl() / texture.model()
});
```

Compile against `api` (`compileOnly`), or use reflection. Add `softdepend: [YuhaSkins]`
to your plugin.yml so YuhaSkins enables first.

## `SkinApi`

| Method | Returns | Notes |
|---|---|---|
| `resolveUsername(String)` | `CompletableFuture<SkinTexture>` | Cached Mojang lookup; validates the username |
| `resolveUrl(String)` | `CompletableFuture<SkinTexture>` | Validates the URL, calls MineSkin V2; cached per URL |
| `applyUsername(UUID, String)` | `CompletableFuture<SkinApplyResult>` | Resolves, persists, applies if the player is online |
| `applyUrl(UUID, String)` | `CompletableFuture<SkinApplyResult>` | Same for URL skins |
| `clear(UUID)` | `CompletableFuture<Void>` | Clears the selection |
| `selectedSkin(UUID)` | `CompletableFuture<Optional<SkinSelection>>` | Fresh database read |
| `libraryPage(UUID, page, size)` | `CompletableFuture<SkinLibraryPage>` | 0-based page, clamped |
| `saveToLibrary(UUID, name)` | `CompletableFuture<SkinLibraryEntry>` | Saves the current selection |
| `deleteFromLibrary(UUID, name)` | `CompletableFuture<Void>` | Deletes an own entry |

- Everything is asynchronous; futures complete exceptionally with
  `SkinApiException` carrying a typed `Reason`.
- `SkinApplyResult`: `APPLIED`, `UNCHANGED` (already applied revision), `NO_SELECTION`.
- Types: `SkinTexture(value, signature, textureHash, model, textureUrl)`,
  `SkinSelection(player, texture, source, sourceValue, revision)`,
  `SkinLibraryEntry`, `SkinLibraryPage`, `SkinSourceType`, `SkinModel`,
  `SkinChangeCause`, `SkinChangeEvent`.

## Events

`SkinChangeEvent` is a plain record (not a Bukkit event) delivered to internal
listeners after a selection change; it is safe to handle on any thread. A Bukkit
event wrapper is not part of 1.0.0 (documented future work).

## Threading contract

Never call blocking operations from `CompletableFuture` callbacks that touch Bukkit
entities. The API never calls a listener on the server thread except through the
platform's entity/global scheduler.

## Velocity

The `api` module is shared source, but registering the API as a Velocity service is
not part of 1.0.0; the proxy module focuses on login profiles and sync relay.
