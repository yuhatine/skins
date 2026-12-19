package cv.yuhatine.skins.common.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.skin.TexturePropertyParser;
import cv.yuhatine.skins.common.validate.UsernameValidator;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Official Mojang API client (only {@code *.mojang.com} and
 * {@code api.minecraftservices.com} hosts are ever contacted).
 *
 * <ul>
 *   <li>name → UUID: {@code GET /users/profiles/minecraft/<name>}</li>
 *   <li>UUID → signed textures: {@code GET /session/minecraft/profile/<uuid>?unsigned=false}</li>
 *   <li>UUID → current name: {@code GET /minecraft/profile/lookup/<uuid>} (optional metadata)</li>
 * </ul>
 *
 * <p>429 responses from Mojang have an empty body and no {@code Retry-After}; a
 * pacing limiter keeps request volume low and a small backoff window is exposed via
 * {@link SkinApiException#retryAfterSeconds()}.</p>
 */
public final class MojangClient {

    public static final String DEFAULT_API_BASE = "https://api.mojang.com";
    public static final String DEFAULT_SESSION_BASE = "https://sessionserver.mojang.com";
    public static final String DEFAULT_SERVICES_BASE = "https://api.minecraftservices.com";

    private static final long RATE_LIMIT_BACKOFF_SECONDS = 3;

    private final HttpJsonClient http;
    private final String apiBase;
    private final String sessionBase;
    private final String servicesBase;
    private final String userAgent;
    private final RateLimiter limiter;
    private final Duration timeout;

    public MojangClient(HttpJsonClient http, String userAgent) {
        this(http, DEFAULT_API_BASE, DEFAULT_SESSION_BASE, DEFAULT_SERVICES_BASE, userAgent,
                new RateLimiter(1500), Duration.ofSeconds(8));
    }

    public MojangClient(HttpJsonClient http, String apiBase, String sessionBase, String servicesBase,
                        String userAgent, RateLimiter limiter, Duration timeout) {
        this.http = http;
        this.apiBase = stripTrailingSlash(apiBase);
        this.sessionBase = stripTrailingSlash(sessionBase);
        this.servicesBase = stripTrailingSlash(servicesBase);
        this.userAgent = userAgent;
        this.limiter = limiter;
        this.timeout = timeout;
    }

    /** Resolves the current UUID of a premium username. */
    public CompletableFuture<UUID> nameToUuid(String username) {
        if (!UsernameValidator.isValid(username)) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.INVALID_USERNAME, "Invalid username: " + username));
        }
        String url = apiBase + "/users/profiles/minecraft/" + username;
        return paced(() -> http.get(url, timeout, headers()))
                .thenApply(response -> {
                    if (response.status() == 200) {
                        JsonObject json = response.json();
                        String id = json.has("id") ? json.get("id").getAsString() : null;
                        if (id == null || id.isBlank()) {
                            throw new CompletionException(new SkinApiException(
                                    SkinApiException.Reason.PLAYER_NOT_FOUND, "No profile id in response"));
                        }
                        return parseUuid(id);
                    }
                    throw new CompletionException(mapFailure(response, "name lookup"));
                });
    }

    /** Fetches the signed {@code textures} property for a UUID. */
    public CompletableFuture<SkinTexture> profileTextures(UUID uuid) {
        String compact = uuid.toString().replace("-", "");
        String url = sessionBase + "/session/minecraft/profile/" + compact + "?unsigned=false";
        return paced(() -> http.get(url, timeout, headers()))
                .thenApply(response -> {
                    if (response.status() == 200) {
                        return parseTextures(response);
                    }
                    throw new CompletionException(mapFailure(response, "profile lookup"));
                });
    }

    /** Current username for a UUID (display metadata only, never an identity key). */
    public CompletableFuture<String> currentName(UUID uuid) {
        String url = servicesBase + "/minecraft/profile/lookup/" + uuid;
        return paced(() -> http.get(url, timeout, headers()))
                .thenApply(response -> {
                    if (response.status() == 200) {
                        JsonObject json = response.json();
                        return json.has("name") ? json.get("name").getAsString() : null;
                    }
                    throw new CompletionException(mapFailure(response, "name lookup"));
                });
    }

    private SkinTexture parseTextures(HttpJsonClient.Response response) {
        JsonObject json = response.json();
        JsonArray properties = json.has("properties") && json.get("properties").isJsonArray()
                ? json.getAsJsonArray("properties") : null;
        if (properties == null) {
            throw new CompletionException(new SkinApiException(
                    SkinApiException.Reason.INVALID_TEXTURE, "Profile has no properties"));
        }
        for (JsonElement element : properties) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject property = element.getAsJsonObject();
            if (property.has("name") && "textures".equals(property.get("name").getAsString())) {
                String value = property.has("value") ? property.get("value").getAsString() : null;
                String signature = property.has("signature") ? property.get("signature").getAsString() : null;
                if (signature == null || signature.isBlank()) {
                    throw new CompletionException(new SkinApiException(
                            SkinApiException.Reason.INVALID_TEXTURE,
                            "Mojang returned an unsigned texture property"));
                }
                try {
                    return TexturePropertyParser.toSkinTexture(value, signature);
                } catch (SkinApiException ex) {
                    throw new CompletionException(ex);
                }
            }
        }
        throw new CompletionException(new SkinApiException(
                SkinApiException.Reason.INVALID_TEXTURE, "Profile has no textures property"));
    }

    private SkinApiException mapFailure(HttpJsonClient.Response response, String operation) {
        int status = response.status();
        if (status == 404 || status == 204) {
            return new SkinApiException(SkinApiException.Reason.PLAYER_NOT_FOUND, "Not found during " + operation);
        }
        if (status == 429 || "OVER_LIMIT".equalsIgnoreCase(response.header("x-minecraft-rate-limit-result"))) {
            return new SkinApiException(SkinApiException.Reason.RATE_LIMITED,
                    "Mojang rate limit during " + operation, null, RATE_LIMIT_BACKOFF_SECONDS);
        }
        if (status == 400) {
            return new SkinApiException(SkinApiException.Reason.PLAYER_NOT_FOUND,
                    "Mojang rejected the request during " + operation);
        }
        return new SkinApiException(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE,
                "Mojang API error " + status + " during " + operation);
    }

    private <T> CompletableFuture<T> paced(java.util.function.Supplier<CompletableFuture<T>> request) {
        long delay = limiter.delayUntilNextRequestMillis();
        limiter.registerRequest();
        CompletableFuture<T> future;
        if (delay <= 0) {
            future = request.get();
        } else {
            future = CompletableFuture.supplyAsync(() -> null,
                            CompletableFuture.delayedExecutor(delay, java.util.concurrent.TimeUnit.MILLISECONDS))
                    .thenCompose(ignored -> request.get());
        }
        return future.exceptionallyCompose(error -> {
            Throwable cause = unwrap(error);
            if (cause instanceof SkinApiException api) {
                return CompletableFuture.failedFuture(api);
            }
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "Mojang request failed", cause));
        });
    }

    private List<HttpJsonClient.Header> headers() {
        return HttpJsonClient.headers("User-Agent", userAgent, "Accept", "application/json");
    }

    private static UUID parseUuid(String raw) {
        String trimmed = raw.trim();
        if (trimmed.length() == 32 && !trimmed.contains("-")) {
            trimmed = trimmed.substring(0, 8) + "-" + trimmed.substring(8, 12) + "-"
                    + trimmed.substring(12, 16) + "-" + trimmed.substring(16, 20) + "-" + trimmed.substring(20);
        }
        try {
            return UUID.fromString(trimmed.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new CompletionException(new SkinApiException(
                    SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "Malformed UUID from Mojang"));
        }
    }

    static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
