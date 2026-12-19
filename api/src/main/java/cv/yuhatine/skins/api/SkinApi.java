package cv.yuhatine.skins.api;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Public, platform-neutral skin API.
 *
 * <p>Every method returns immediately; all network, database and platform work
 * happens asynchronously. Futures complete exceptionally with
 * {@link SkinApiException} carrying a typed {@link SkinApiException.Reason}.</p>
 */
public interface SkinApi {

    /** Resolves the current premium skin of a Minecraft username. Does not apply it. */
    CompletableFuture<SkinTexture> resolveUsername(String username);

    /** Generates a signed skin from an allowed image URL through MineSkin. Does not apply it. */
    CompletableFuture<SkinTexture> resolveUrl(String url);

    /** Applies a premium username's skin to a player and persists the selection. */
    CompletableFuture<SkinApplyResult> applyUsername(UUID player, String username);

    /** Applies a MineSkin URL skin to a player and persists the selection. */
    CompletableFuture<SkinApplyResult> applyUrl(UUID player, String url);

    /** Clears the player's YuhaSkins selection (their own skin returns on next join). */
    CompletableFuture<Void> clear(UUID player);

    /** The player's selected skin as currently known (cache first, then database). */
    CompletableFuture<Optional<SkinSelection>> selectedSkin(UUID player);

    /** Saved library page, 0-based. */
    CompletableFuture<SkinLibraryPage> libraryPage(UUID player, int page, int pageSize);

    /** Saves the player's currently selected skin under {@code name}. */
    CompletableFuture<SkinLibraryEntry> saveToLibrary(UUID player, String name);

    /** Deletes one of the player's own library entries. */
    CompletableFuture<Void> deleteFromLibrary(UUID player, String name);
}
