package cv.yuhatine.skins.paper.i18n;

import cv.yuhatine.skins.api.SkinApiException;
import org.bukkit.command.CommandSender;

import java.util.Map;

/** Maps typed skin errors to localized messages. */
public final class Failures {

    private Failures() {
    }

    public static String messageKey(SkinApiException.Reason reason) {
        return switch (reason) {
            case INVALID_USERNAME -> "errors.invalid-username";
            case INVALID_URL -> "errors.invalid-url";
            case URL_NOT_ALLOWED -> "errors.url-not-allowed";
            case DNS_FAILURE -> "errors.dns-failure";
            case PLAYER_NOT_FOUND -> "errors.skin-not-found";
            case RATE_LIMITED -> "errors.rate-limited";
            case INVALID_IMAGE -> "errors.invalid-image";
            case INVALID_TEXTURE -> "errors.invalid-texture";
            case SKIN_SERVICE_UNAVAILABLE -> "errors.service-unavailable";
            case STORAGE_UNAVAILABLE -> "errors.database-error";
            case LIBRARY_FULL -> "errors.library-full";
            case LIBRARY_ENTRY_EXISTS -> "errors.library-exists";
            case LIBRARY_ENTRY_NOT_FOUND -> "errors.library-not-found";
            case REQUEST_IN_PROGRESS -> "errors.request-in-progress";
            case NO_SELECTION -> "errors.no-selection";
            case CANCELLED, INTERNAL -> "errors.generic";
        };
    }

    public static void send(Messages messages, CommandSender to, Throwable error) {
        Throwable cause = error;
        while (cause != null && !(cause instanceof SkinApiException) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof SkinApiException api) {
            String key = messageKey(api.reason());
            messages.send(to, key, Map.of(
                    "error", safe(api.getMessage()),
                    "seconds", String.valueOf(Math.max(1L, api.retryAfterSeconds()))));
            return;
        }
        messages.send(to, "errors.generic", Map.of("error", safe(cause == null ? "" : cause.getMessage())));
    }

    private static String safe(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        return value.length() > 160 ? value.substring(0, 160) + "..." : value;
    }
}
