package cv.yuhatine.skins.api;

import java.time.Instant;
import java.util.Objects;

/** One entry of a player's saved skin library. */
public record SkinLibraryEntry(
        long id,
        String name,
        SkinTexture texture,
        SkinSourceType source,
        String sourceValue,
        boolean visibleToOthers,
        Instant createdAt) {

    public SkinLibraryEntry {
        Objects.requireNonNull(name, "name");
    }
}
