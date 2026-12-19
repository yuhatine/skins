package cv.yuhatine.skins.api;

import java.util.Objects;
import java.util.UUID;

/** A player's current selection as stored in the database. */
public record SkinSelection(UUID player, SkinTexture texture, SkinSourceType source, String sourceValue, long revision) {

    public SkinSelection {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(texture, "texture");
        Objects.requireNonNull(source, "source");
    }
}
