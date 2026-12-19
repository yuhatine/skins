package cv.yuhatine.skins.common.config;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Redacts secret-looking values before anything is logged or included in error
 * messages. Keys matching password/token/secret/api key patterns are replaced.
 */
public final class LogRedactor {

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i).*(password|passwd|secret|token|api[-_]?key|authorization|credential).*");

    private static final String MASK = "***";

    private LogRedactor() {
    }

    public static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEY.matcher(key).matches();
    }

    /** Replaces the value part of {@code key: value} lines whose key looks sensitive. */
    public static String redact(String line) {
        if (line == null || line.isEmpty()) {
            return line;
        }
        int separator = indexOfSeparator(line);
        if (separator < 0) {
            return line;
        }
        String key = line.substring(0, separator);
        if (!isSensitiveKey(key)) {
            return line;
        }
        return key + line.charAt(separator) + MASK;
    }

    /** Removes user info from URLs before logging. */
    public static String redactUrl(String url) {
        if (url == null) {
            return null;
        }
        try {
            java.net.URI uri = new java.net.URI(url);
            if (uri.getRawUserInfo() != null) {
                java.net.URI safe = new java.net.URI(uri.getScheme(), null, uri.getHost(), uri.getPort(),
                        uri.getPath(), uri.getQuery(), uri.getFragment());
                return safe.toString();
            }
            return url;
        } catch (Exception ex) {
            return MASK;
        }
    }

    public static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }

    private static int indexOfSeparator(String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ':' || c == '=') {
                return i;
            }
        }
        return -1;
    }

    public static String lower(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }
}
