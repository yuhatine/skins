package cv.yuhatine.skins.common.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.skin.TexturePropertyParser;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * MineSkin V2 client (queue-based generation with a sync fallback).
 *
 * <p>Flow: {@code POST /v2/queue} → poll {@code GET /v2/queue/<id>} every
 * {@code pollInterval} until the job completes → read
 * {@code skin.texture.data.value|signature}. If the queue endpoint is unavailable
 * (older deployment, {@code 404/405}) the client falls back to the synchronous
 * {@code POST /v2/generate}.</p>
 *
 * <p>Rate limiting follows MineSkin's own guidance: a global pacing limiter is
 * updated from {@code rateLimit.next.relative} in every response, and 429s surface
 * as {@code RATE_LIMITED} with a {@code retryAfterSeconds} hint.</p>
 */
public final class MineSkinClient {

    public static final String DEFAULT_BASE_URL = "https://api.mineskin.org";
    private static final int MAX_POLLS = 30;

    private final HttpJsonClient http;
    private final String baseUrl;
    private final String apiKey;
    private final String userAgent;
    private final RateLimiter limiter;
    private final Duration requestTimeout;
    private final Duration pollInterval;
    private final Duration syncTimeout;

    public MineSkinClient(HttpJsonClient http, String baseUrl, String apiKey, String userAgent,
                          RateLimiter limiter, Duration requestTimeout, Duration pollInterval, Duration syncTimeout) {
        this.http = http;
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey.trim();
        this.userAgent = userAgent;
        this.limiter = limiter;
        this.requestTimeout = requestTimeout;
        this.pollInterval = pollInterval;
        this.syncTimeout = syncTimeout;
    }

    /**
     * Generates a signed skin from a URL (already validated by the caller).
     * Never blocks the caller; completes exceptionally with {@link SkinApiException}.
     */
    public CompletableFuture<SkinTexture> generateFromUrl(String url) {
        return waitForRateLimit()
                .thenCompose(ignored -> submitQueue(url))
                .exceptionallyCompose(error -> {
                    Throwable cause = MojangClient.unwrap(error);
                    if (cause instanceof SkinApiException api
                            && (api.reason() == SkinApiException.Reason.INTERNAL)) {
                        // Queue submission unsupported on this deployment: sync fallback.
                        return waitForRateLimit().thenCompose(ignored -> submitSync(url));
                    }
                    return CompletableFuture.failedFuture(error);
                });
    }

    private CompletableFuture<Void> waitForRateLimit() {
        long delay = limiter.delayUntilNextRequestMillis();
        if (delay <= 0) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.runAsync(() -> { },
                CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS));
    }

    private CompletableFuture<SkinTexture> submitQueue(String url) {
        JsonObject body = new JsonObject();
        body.addProperty("url", url);
        body.addProperty("visibility", "public");
        String requestUrl = baseUrl + "/v2/queue";
        limiter.registerRequest();
        return http.postJson(requestUrl, body.toString(), requestTimeout, headers())
                .thenCompose(response -> handleGenerateResponse(response, requestUrl, url));
    }

    private CompletableFuture<SkinTexture> handleGenerateResponse(HttpJsonClient.Response response,
                                                                 String requestUrl, String url) {
        updateLimiter(response);
        int status = response.status();
        if (status == 200 || status == 202) {
            JsonObject json = response.json();
            JsonObject skin = json.has("skin") ? asObject(json.get("skin")) : null;
            if (skin != null && asObject(skin.get("texture")) != null) {
                return CompletableFuture.completedFuture(parseTexture(skin));
            }
            JsonObject job = asObject(json.get("job"));
            String jobId = job != null && job.has("id") ? job.get("id").getAsString() : null;
            if (jobId != null) {
                return pollJob(jobId);
            }
        }
        if (status == 404 || status == 405) {
            // Queue API not available: fall back to the synchronous endpoint.
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.INTERNAL, "MineSkin queue endpoint unavailable"));
        }
        return CompletableFuture.failedFuture(mapError(response, requestUrl));
    }

    private CompletableFuture<SkinTexture> pollJob(String jobId) {
        return pollAttempt(jobId, 1);
    }

    private CompletableFuture<SkinTexture> pollAttempt(String jobId, int attempt) {
        if (attempt > MAX_POLLS) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "MineSkin job timed out"));
        }
        String queueUrl = baseUrl + "/v2/queue/" + jobId;
        return waitForRateLimit()
                .thenCompose(ignored -> {
                    limiter.registerRequest();
                    return http.get(queueUrl, requestTimeout, headers());
                })
                .thenCompose(response -> {
                    updateLimiter(response);
                    int status = response.status();
                    if (status == 200) {
                        JsonObject json = response.json();
                        JsonObject job = asObject(json.get("job"));
                        String jobStatus = job != null && job.has("status")
                                ? job.get("status").getAsString() : null;
                        JsonObject skin = asObject(json.get("skin"));
                        if (skin != null && asObject(skin.get("texture")) != null) {
                            return CompletableFuture.completedFuture(parseTexture(skin));
                        }
                        if ("failed".equalsIgnoreCase(jobStatus)) {
                            return CompletableFuture.failedFuture(new SkinApiException(
                                    SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "MineSkin job failed"));
                        }
                        return delayThenPoll(jobId, attempt + 1);
                    }
                    if (status == 429) {
                        return delayThenPoll(jobId, attempt + 1);
                    }
                    return CompletableFuture.failedFuture(mapError(response, queueUrl));
                })
                .exceptionallyCompose(error -> {
                    Throwable cause = MojangClient.unwrap(error);
                    if (cause instanceof SkinApiException api
                            && api.reason() == SkinApiException.Reason.RATE_LIMITED
                            && attempt < MAX_POLLS) {
                        return delayThenPoll(jobId, attempt + 1);
                    }
                    if (cause instanceof SkinApiException) {
                        return CompletableFuture.failedFuture(cause);
                    }
                    return CompletableFuture.failedFuture(new SkinApiException(
                            SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "MineSkin polling failed", cause));
                });
    }

    private CompletableFuture<SkinTexture> delayThenPoll(String jobId, int attempt) {
        return CompletableFuture.runAsync(() -> { },
                        CompletableFuture.delayedExecutor(pollInterval.toMillis(), TimeUnit.MILLISECONDS))
                .thenCompose(ignored -> pollAttempt(jobId, attempt));
    }

    private CompletableFuture<SkinTexture> submitSync(String url) {
        JsonObject body = new JsonObject();
        body.addProperty("url", url);
        body.addProperty("visibility", "public");
        String requestUrl = baseUrl + "/v2/generate";
        limiter.registerRequest();
        return http.postJson(requestUrl, body.toString(), syncTimeout, headers())
                .thenApply(response -> {
                    updateLimiter(response);
                    if (response.status() != 200) {
                        throw new CompletionException(mapError(response, requestUrl));
                    }
                    JsonObject skin = asObject(response.json().get("skin"));
                    if (skin == null || asObject(skin.get("texture")) == null) {
                        throw new CompletionException(new SkinApiException(
                                SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "MineSkin returned no texture"));
                    }
                    return parseTexture(skin);
                });
    }

    private SkinTexture parseTexture(JsonObject skin) {
        JsonObject texture = asObject(skin.get("texture"));
        JsonObject data = texture != null ? asObject(texture.get("data")) : null;
        if (data == null) {
            throw new CompletionException(new SkinApiException(
                    SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE, "MineSkin returned no texture data"));
        }
        String value = data.has("value") ? data.get("value").getAsString() : null;
        String signature = data.has("signature") ? data.get("signature").getAsString() : null;
        try {
            return TexturePropertyParser.toSkinTexture(value, signature);
        } catch (SkinApiException ex) {
            throw new CompletionException(ex);
        }
    }

    private SkinApiException mapError(HttpJsonClient.Response response, String requestUrl) {
        updateLimiter(response);
        int status = response.status();
        if (status == 429) {
            long retryAfter = Math.max(1L, limiter.delayUntilNextRequestMillis() / 1000L);
            return new SkinApiException(SkinApiException.Reason.RATE_LIMITED,
                    "MineSkin rate limit", null, retryAfter);
        }
        String code = firstErrorCode(response);
        long retryAfter = Math.max(0L, limiter.delayUntilNextRequestMillis() / 1000L);
        return switch (code) {
            case "invalid_image", "invalid_image_url", "invalid_content_type", "missing_file" ->
                    new SkinApiException(SkinApiException.Reason.INVALID_IMAGE,
                            "MineSkin rejected the image: " + code, null, retryAfter);
            case "blocked_url_host", "validation_error", "invalid_request" ->
                    new SkinApiException(SkinApiException.Reason.URL_NOT_ALLOWED,
                            "MineSkin rejected the URL: " + code, null, retryAfter);
            case "invalid_user", "invalid_uuid", "user_not_found" ->
                    new SkinApiException(SkinApiException.Reason.INVALID_USERNAME,
                            "MineSkin rejected the user: " + code, null, retryAfter);
            case "invalid_api_key", "invalid_api_client", "invalid_api_origin", "invalid_api_agent" ->
                    new SkinApiException(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE,
                            "MineSkin API key rejected (" + code + ")", null, retryAfter);
            case "no_account_available", "skin_change_failed", "generator_timeout", "job_failed" ->
                    new SkinApiException(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE,
                            "MineSkin could not generate a skin (" + code + ")", null, retryAfter);
            case "rate_limit" ->
                    new SkinApiException(SkinApiException.Reason.RATE_LIMITED,
                            "MineSkin rate limit", null, retryAfter);
            default -> new SkinApiException(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE,
                    "MineSkin error " + status + (code.isEmpty() ? "" : " (" + code + ")")
                            + " at " + requestUrl, null, retryAfter);
        };
    }

    private String firstErrorCode(HttpJsonClient.Response response) {
        try {
            JsonArray errors = response.json().getAsJsonArray("errors");
            if (errors != null && !errors.isEmpty()) {
                JsonElement first = errors.get(0);
                if (first.isJsonObject() && first.getAsJsonObject().has("code")) {
                    return first.getAsJsonObject().get("code").getAsString();
                }
            }
        } catch (RuntimeException ignored) {
            // fall through to empty code
        }
        return "";
    }

    private void updateLimiter(HttpJsonClient.Response response) {
        try {
            JsonObject json = response.json();
            JsonObject rateLimit = asObject(json.get("rateLimit"));
            if (rateLimit == null) {
                return;
            }
            JsonObject next = asObject(rateLimit.get("next"));
            if (next != null && next.has("relative")) {
                limiter.updateFromServerDelay(next.get("relative").getAsLong());
            }
            JsonObject delay = asObject(rateLimit.get("delay"));
            if (delay != null && delay.has("millis")) {
                limiter.updateFromServerDelay(delay.get("millis").getAsLong());
            }
        } catch (RuntimeException ignored) {
            // Malformed rate limit info must never break a successful response.
        }
    }

    private List<HttpJsonClient.Header> headers() {
        HttpJsonClient.Header userAgentHeader = new HttpJsonClient.Header("User-Agent", userAgent);
        if (apiKey == null) {
            return List.of(userAgentHeader);
        }
        return List.of(userAgentHeader, new HttpJsonClient.Header("Authorization", "Bearer " + apiKey));
    }

    private static boolean isRetryable(Throwable error) {
        if (error instanceof SkinApiException api) {
            return api.reason() == SkinApiException.Reason.RATE_LIMITED
                    || api.reason() == SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE;
        }
        return true;
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
