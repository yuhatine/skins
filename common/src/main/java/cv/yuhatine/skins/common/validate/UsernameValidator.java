package cv.yuhatine.skins.common.validate;

/**
 * Minecraft username rules: 1–16 characters, {@code A-Z a-z 0-9 _}.
 *
 * <p>Deliberately rejects unicode/whitespace/homoglyphs even though some servers
 * accept them: usernames are sent to the official Mojang API and stored in the
 * database.</p>
 */
public final class UsernameValidator {

    private static final int MAX_LENGTH = 16;
    private static final java.util.regex.Pattern VALID =
            java.util.regex.Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    private UsernameValidator() {
    }

    public static boolean isValid(String raw) {
        return raw != null && VALID.matcher(raw).matches();
    }

    public static ValidationResult validate(String raw) {
        if (raw == null || raw.isBlank()) {
            return ValidationResult.fail(ValidationResult.Reason.BLANK);
        }
        if (raw.length() > MAX_LENGTH) {
            return ValidationResult.fail(ValidationResult.Reason.TOO_LONG);
        }
        if (!VALID.matcher(raw).matches()) {
            return ValidationResult.fail(ValidationResult.Reason.INVALID_USERNAME);
        }
        return ValidationResult.ok();
    }
}
