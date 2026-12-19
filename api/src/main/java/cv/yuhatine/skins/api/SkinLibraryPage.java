package cv.yuhatine.skins.api;

import java.util.List;

/**
 * A page of a player's saved skin library.
 *
 * <p>{@code page} is 0-based. {@code totalPages} is at least 1 even for an empty
 * library so UI code can always compute bounds safely.</p>
 */
public record SkinLibraryPage(
        List<SkinLibraryEntry> entries,
        int page,
        int pageSize,
        long totalEntries,
        int totalPages) {

    public SkinLibraryPage {
        entries = List.copyOf(entries);
        page = Math.max(0, page);
        pageSize = Math.max(1, pageSize);
        totalPages = Math.max(1, totalPages);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public boolean hasNextPage() {
        return page + 1 < totalPages;
    }

    public boolean hasPreviousPage() {
        return page > 0;
    }
}
