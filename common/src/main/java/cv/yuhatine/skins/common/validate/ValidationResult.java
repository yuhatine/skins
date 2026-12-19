package cv.yuhatine.skins.common.validate;

/**
 * Result of an input validation. {@code valid} is false only for malformed or
 * policy-rejected input; the reason is always a stable enum (not a user string).
 */
public record ValidationResult(boolean valid, Reason reason) {

    public enum Reason {
        NONE,
        BLANK,
        TOO_LONG,
        INVALID_USERNAME,
        UNSUPPORTED_SCHEME,
        CREDENTIALS_IN_URL,
        INVALID_URL,
        MISSING_HOST,
        UNSUPPORTED_PORT,
        IP_LITERAL,
        BLOCKED_HOST,
        PUBLIC_HOST_REQUIRED
    }

    public static ValidationResult ok() {
        return new ValidationResult(true, Reason.NONE);
    }

    public static ValidationResult fail(Reason reason) {
        return new ValidationResult(false, reason);
    }

    /** Message key suffix used by the platform to render a localized error. */
    public String messageKey() {
        return reason.name().toLowerCase(java.util.Locale.ROOT);
    }
}
