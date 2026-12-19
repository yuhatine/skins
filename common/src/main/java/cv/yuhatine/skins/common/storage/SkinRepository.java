package cv.yuhatine.skins.common.storage;

import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Asynchronous persistence boundary for skin selections and libraries.
 * Implementations must never block the calling thread; every method returns a
 * future completed from the storage executor.
 */
public interface SkinRepository extends AutoCloseable {

    /** Initialises the backend (pool, connectivity, migrations). */
    CompletableFuture<Void> init();

    /** Current selection of a player, with a fresh revision read from the database. */
    CompletableFuture<Optional<SkinSelection>> findSelection(UUID player);

    /**
     * Atomically stores the texture (content-addressed), records the selection and
     * increments the player's revision.
     */
    CompletableFuture<SkinSelection> select(UUID player, String username, SkinSourceType source,
                                            String sourceValue, SkinTexture texture);

    /** Removes the player's selection (revision still increments so other servers observe it). */
    CompletableFuture<Void> clearSelection(UUID player);

    /** Saves a skin into the player's library under {@code name}. Fails if the name is taken. */
    CompletableFuture<SkinLibraryEntry> saveLibraryEntry(UUID player, String name, SkinTexture texture,
                                                         SkinSourceType source, String sourceValue);

    CompletableFuture<Optional<SkinLibraryEntry>> findLibraryEntry(UUID player, String name);

    /** 0-based page of a player's library, newest first. */
    CompletableFuture<SkinLibraryPage> libraryPage(UUID player, int page, int pageSize);

    CompletableFuture<Void> deleteLibraryEntry(UUID player, String name);

    /** Library entries whose display name contains {@code query} (case-insensitive). */
    CompletableFuture<List<SkinLibraryEntry>> searchLibrary(UUID player, String query, int limit);

    CompletableFuture<Long> countLibrary(UUID player);

    /** Health / diagnostic snapshot. Never throws; reports availability in the record. */
    CompletableFuture<StorageStatus> status();

    @Override
    void close();

    record StorageStatus(boolean available, String backend, int poolActive, int poolIdle, int poolTotal,
                         int schemaVersion, long latencyMs, String detail) {
        public static StorageStatus unavailable(String backend, String detail) {
            return new StorageStatus(false, backend, 0, 0, 0, -1, -1, detail);
        }
    }
}
