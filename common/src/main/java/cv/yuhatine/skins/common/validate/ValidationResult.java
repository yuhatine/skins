package cv.yuhatine.skins.common.validate;

/**
 * Result of an input validation. {@code valid} is false only for malformed or
 * policy-rejected input; the reason is always a stable enum (not a user string).
 *
 * @param host  the normalized lower-case host when a URL passed syntax validation
 *              (used by the async DNS step), otherwise {@code null}
 */
public record ValidationResult(boolean valid, Reason reason, String host) {

    public enum Reason {
        NONE,
        BLANK,
        TOO_LONG,
        INVALID_USERNAME,
        INVALID_URL,
        UNSUPPORTED_SCHEME,
        CREDENTIALS_IN_URL,
        INVALID_URL_HOST,
        MISSING_HOST,
        UNSUPPORTED_PORT,
        IP_LITERAL,
        BLOCKED_HOST,
        PUBLIC_HOST_REQUIRED,
        /** DNS resolution failed, timed out, or the resolver was saturated. */
        DNS_FAILURE
    }

    public static ValidationResult ok() {
        return ok(null);
    }

    public static ValidationResult ok(String host) {
        return new ValidationResult(true, Reason.NONE, host);
    }

    public static ValidationResult fail(Reason reason) {
        return new ValidationResult(false, reason, null);
    }

    /** Message key suffix used by the platform to render a localized error. */
    public String messageKey() {
        return reason.name().toLowerCase(java.util.Locale.ROOT);
    }
}
