package cv.yuhatine.skins.api;

/**
 * Fired after a player's selected skin changed (async-safe; no Bukkit objects are
 * passed besides the player id).
 */
public record SkinChangeEvent(
        java.util.UUID player,
        SkinTexture texture,
        SkinSourceType source,
        String sourceValue,
        long revision,
        SkinChangeCause cause) {
}
