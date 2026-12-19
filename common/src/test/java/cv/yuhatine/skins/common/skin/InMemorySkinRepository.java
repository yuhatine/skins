package cv.yuhatine.skins.common.skin;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.storage.SkinRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** In-memory repository used to test the service orchestration without a database. */
final class InMemorySkinRepository implements SkinRepository {

    private final Map<UUID, SkinSelection> selections = new LinkedHashMap<>();
    private final Map<UUID, Long> revisions = new LinkedHashMap<>();
    private final Map<UUID, List<SkinLibraryEntry>> libraries = new LinkedHashMap<>();
    private long entryIdCounter;

    @Override
    public synchronized CompletableFuture<Void> init() {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public synchronized CompletableFuture<Optional<SkinSelection>> findSelection(UUID player) {
        return CompletableFuture.completedFuture(Optional.ofNullable(selections.get(player)));
    }

    @Override
    public synchronized CompletableFuture<SkinSelection> select(UUID player, String username,
                                                                SkinSourceType source, String sourceValue,
                                                                SkinTexture texture) {
        long revision = revisions.merge(player, 1L, (old, one) -> old + one);
        SkinSelection selection = new SkinSelection(player, texture, source, sourceValue, revision);
        selections.put(player, selection);
        return CompletableFuture.completedFuture(selection);
    }

    @Override
    public synchronized CompletableFuture<Void> clearSelection(UUID player) {
        revisions.merge(player, 1L, (old, one) -> old + one);
        selections.remove(player);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public synchronized CompletableFuture<SkinLibraryEntry> saveLibraryEntry(UUID player, String name,
                                                                             SkinTexture texture,
                                                                             SkinSourceType source,
                                                                             String sourceValue) {
        List<SkinLibraryEntry> library = libraries.computeIfAbsent(player, key -> new ArrayList<>());
        for (SkinLibraryEntry entry : library) {
            if (entry.name().equalsIgnoreCase(name)) {
                return CompletableFuture.failedFuture(new SkinApiException(
                        SkinApiException.Reason.LIBRARY_ENTRY_EXISTS, "Entry exists: " + name));
            }
        }
        SkinLibraryEntry entry = new SkinLibraryEntry(++entryIdCounter, name, texture, source, sourceValue,
                false, Instant.now());
        library.add(0, entry);
        return CompletableFuture.completedFuture(entry);
    }

    @Override
    public synchronized CompletableFuture<Optional<SkinLibraryEntry>> findLibraryEntry(UUID player, String name) {
        List<SkinLibraryEntry> library = libraries.getOrDefault(player, List.of());
        return CompletableFuture.completedFuture(library.stream()
                .filter(entry -> entry.name().equals(name)).findFirst());
    }

    @Override
    public synchronized CompletableFuture<SkinLibraryPage> libraryPage(UUID player, int page, int pageSize) {
        List<SkinLibraryEntry> all = libraries.getOrDefault(player, List.of());
        int size = Math.max(1, pageSize);
        int totalPages = Math.max(1, (all.size() + size - 1) / size);
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        int from = Math.min(all.size(), safePage * size);
        int to = Math.min(all.size(), from + size);
        return CompletableFuture.completedFuture(
                new SkinLibraryPage(new ArrayList<>(all.subList(from, to)), safePage, size, all.size(), totalPages));
    }

    @Override
    public synchronized CompletableFuture<Void> deleteLibraryEntry(UUID player, String name) {
        List<SkinLibraryEntry> library = libraries.getOrDefault(player, List.of());
        SkinLibraryEntry victim = library.stream().filter(entry -> entry.name().equals(name)).findFirst().orElse(null);
        if (victim == null) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.LIBRARY_ENTRY_NOT_FOUND, "Entry not found: " + name));
        }
        library.remove(victim);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public synchronized CompletableFuture<List<SkinLibraryEntry>> searchLibrary(UUID player, String query, int limit) {
        String needle = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        List<SkinLibraryEntry> result = new ArrayList<>();
        for (SkinLibraryEntry entry : libraries.getOrDefault(player, List.of())) {
            if (entry.name().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                result.add(entry);
            }
            if (result.size() >= limit) {
                break;
            }
        }
        return CompletableFuture.completedFuture(result);
    }

    @Override
    public synchronized CompletableFuture<Long> countLibrary(UUID player) {
        return CompletableFuture.completedFuture((long) libraries.getOrDefault(player, List.of()).size());
    }

    @Override
    public synchronized CompletableFuture<StorageStatus> status() {
        return CompletableFuture.completedFuture(
                new StorageStatus(true, "memory", 1, 0, 1, 1, 0L, "ok"));
    }

    @Override
    public void close() {
    }

    synchronized long revisionOf(UUID player) {
        return revisions.getOrDefault(player, 0L);
    }
}
