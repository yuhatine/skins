package cv.yuhatine.skins.api;

/**
 * Typed failure raised by skin operations. {@link #reason()} maps to a localized
 * message key on the platform side.
 */
public class SkinApiException extends Exception {

    public enum Reason {
        INVALID_USERNAME,
        INVALID_URL,
        URL_NOT_ALLOWED,
        DNS_FAILURE,
        PLAYER_NOT_FOUND,
        RATE_LIMITED,
        SKIN_SERVICE_UNAVAILABLE,
        INVALID_IMAGE,
        INVALID_TEXTURE,
        STORAGE_UNAVAILABLE,
        LIBRARY_FULL,
        LIBRARY_ENTRY_EXISTS,
        LIBRARY_ENTRY_NOT_FOUND,
        REQUEST_IN_PROGRESS,
        NO_SELECTION,
        CANCELLED,
        INTERNAL
    }

    private final Reason reason;
    private final long retryAfterSeconds;

    public SkinApiException(Reason reason, String message) {
        this(reason, message, null, 0L);
    }

    public SkinApiException(Reason reason, String message, Throwable cause) {
        this(reason, message, cause, 0L);
    }

    public SkinApiException(Reason reason, String message, Throwable cause, long retryAfterSeconds) {
        super(message, cause);
        this.reason = reason;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public Reason reason() {
        return reason;
    }

    /** Seconds until the caller may retry, or 0 when unknown / not applicable. */
    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
