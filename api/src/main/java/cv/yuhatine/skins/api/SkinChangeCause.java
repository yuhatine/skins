package cv.yuhatine.skins.api;

/**
 * What caused a skin change. Carried by {@link SkinChangeEvent}.
 */
public enum SkinChangeCause {
    USER_USERNAME,
    USER_URL,
    ADMIN,
    JOIN_SYNC,
    BEDROCK,
    CLEAR
}
