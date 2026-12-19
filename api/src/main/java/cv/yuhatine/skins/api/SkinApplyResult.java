package cv.yuhatine.skins.api;

/** Outcome of a skin selection request. */
public enum SkinApplyResult {
    /** A new skin was selected and applied. */
    APPLIED,
    /** The selection in the database is already the one applied for this session. */
    UNCHANGED,
    /** The player has no YuhaSkins selection (nothing to apply). */
    NO_SELECTION
}
