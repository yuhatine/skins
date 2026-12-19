package cv.yuhatine.skins.api;

/**
 * Where a skin came from.
 */
public enum SkinSourceType {
    /** Resolved from a premium Minecraft username via the official Mojang APIs. */
    MOJANG,
    /** Generated from an image URL through MineSkin. */
    MINESKIN_URL,
    /** Re-applied from this player's saved library. */
    LIBRARY,
    /** Converted from a Bedrock player's skin (Floodgate/Geyser). */
    BEDROCK,
    /** Set by an administrator. */
    ADMIN
}
