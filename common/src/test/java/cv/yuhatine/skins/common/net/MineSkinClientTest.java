package cv.yuhatine.skins.common.net;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinTexture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class MineSkinClientTest {

    private StubHttpServer server;

    @BeforeEach
    void setUp() throws Exception {
        server = new StubHttpServer();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private MineSkinClient newClient(String apiKey) {
        return new MineSkinClient(new HttpJsonClient(Duration.ofSeconds(2)), server.baseUrl(), apiKey,
                "YuhaSkins/1.0.0 (test)", new RateLimiter(1L),
                Duration.ofSeconds(2), Duration.ofMillis(15), Duration.ofSeconds(2));
    }

    private String value() {
        return TextureTestSupport.encode(
                TextureTestSupport.textureJson("https://textures.minecraft.net/texture/mineskinhash", "classic"));
    }

    private String skinJson() {
        return "{\"success\":true,\"skin\":{\"uuid\":\"11111111-1111-1111-1111-111111111111\","
                + "\"texture\":{\"data\":{\"value\":\"" + value() + "\",\"signature\":\"bWluZXNraW4tc2ln\"}},"
                + "\"duplicate\":false},\"rateLimit\":{\"next\":{\"relative\":0}}}";
    }

    @Test
    void queueGenerationPollsUntilCompleted() throws Exception {
        AtomicInteger polls = new AtomicInteger();
        server.on("/v2/queue", request -> StubHttpServer.Response.json(202,
                "{\"success\":true,\"job\":{\"id\":\"job-1\",\"status\":\"waiting\"}}"));
        server.on("/v2/queue/job-1", request -> {
            int call = polls.incrementAndGet();
            if (call == 1) {
                return StubHttpServer.Response.json(200,
                        "{\"success\":true,\"job\":{\"id\":\"job-1\",\"status\":\"active\"}}");
            }
            return StubHttpServer.Response.json(200,
                    "{\"success\":true,\"job\":{\"id\":\"job-1\",\"status\":\"completed\"},\"skin\":"
                            + "{\"texture\":{\"data\":{\"value\":\"" + value()
                            + "\",\"signature\":\"bWluZXNraW4tc2ln\"}},\"duplicate\":false}}");
        });

        SkinTexture texture = newClient(null).generateFromUrl("https://example.com/skin.png")
                .get(10, TimeUnit.SECONDS);
        assertThat(texture.signature()).isEqualTo("bWluZXNraW4tc2ln");
        assertThat(texture.textureUrl()).isEqualTo("https://textures.minecraft.net/texture/mineskinhash");
        assertThat(polls.get()).isEqualTo(2);
        assertThat(server.requests().get(0).body()).contains("\"url\":\"https://example.com/skin.png\"");
    }

    @Test
    void fallsBackToSyncGenerateWhenQueueIsUnavailable() throws Exception {
        server.on("/v2/queue", request -> StubHttpServer.Response.json(404, "{\"success\":false}"));
        server.on("/v2/generate", request -> StubHttpServer.Response.json(200, skinJson()));

        SkinTexture texture = newClient(null).generateFromUrl("https://example.com/skin.png")
                .get(10, TimeUnit.SECONDS);
        assertThat(texture.signature()).isEqualTo("bWluZXNraW4tc2ln");
        assertThat(server.requestCount("/v2/generate")).isEqualTo(1);
    }

    @Test
    void mapsInvalidImageError() {
        server.on("/v2/queue", request -> StubHttpServer.Response.json(400,
                "{\"success\":false,\"errors\":[{\"code\":\"invalid_image\",\"message\":\"bad\"}]}"));
        assertThat(failure(newClient(null).generateFromUrl("https://example.com/x.png")).reason())
                .isEqualTo(SkinApiException.Reason.INVALID_IMAGE);
    }

    @Test
    void mapsRateLimitWithRetryHint() {
        server.on("/v2/queue", request -> new StubHttpServer.Response(429,
                "{\"success\":false,\"errors\":[{\"code\":\"rate_limit\",\"message\":\"slow down\"}],"
                        + "\"rateLimit\":{\"next\":{\"relative\":2500}}}",
                java.util.Map.of()));
        SkinApiException error = failure(newClient(null).generateFromUrl("https://example.com/x.png"));
        assertThat(error.reason()).isEqualTo(SkinApiException.Reason.RATE_LIMITED);
        assertThat(error.retryAfterSeconds()).isGreaterThanOrEqualTo(2L);
    }

    @Test
    void jobFailureIsServiceUnavailable() {
        server.on("/v2/queue", request -> StubHttpServer.Response.json(202,
                "{\"success\":true,\"job\":{\"id\":\"job-2\",\"status\":\"waiting\"}}"));
        server.on("/v2/queue/job-2", request -> new StubHttpServer.Response(500,
                "{\"success\":false,\"errors\":[{\"code\":\"no_account_available\"}]}", java.util.Map.of()));
        assertThat(failure(newClient(null).generateFromUrl("https://example.com/x.png")).reason())
                .isEqualTo(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE);
    }

    @Test
    void apiKeyIsSentAsBearerTokenOnlyWhenConfigured() throws Exception {
        server.on("/v2/queue", request -> new StubHttpServer.Response(202,
                "{\"success\":true,\"job\":{\"id\":\"job-3\",\"status\":\"waiting\"}}", java.util.Map.of()));
        server.on("/v2/queue/job-3", request -> StubHttpServer.Response.json(200,
                "{\"success\":true,\"job\":{\"id\":\"job-3\",\"status\":\"completed\"},\"skin\":"
                        + "{\"texture\":{\"data\":{\"value\":\"" + value()
                        + "\",\"signature\":\"bWluZXNraW4tc2ln\"}}}}"));

        newClient("msk_secret_key").generateFromUrl("https://example.com/skin.png").get(10, TimeUnit.SECONDS);
        assertThat(server.requests().get(0).header("Authorization")).isEqualTo("Bearer msk_secret_key");
        assertThat(server.requests().get(0).header("User-Agent")).isEqualTo("YuhaSkins/1.0.0 (test)");
    }

    private static SkinApiException failure(java.util.concurrent.CompletableFuture<?> future) {
        try {
            future.get(10, TimeUnit.SECONDS);
        } catch (Exception error) {
            Throwable cause = error;
            while (cause instanceof CompletionException || cause instanceof ExecutionException) {
                cause = cause.getCause();
            }
            assertThat(cause).isInstanceOf(SkinApiException.class);
            return (SkinApiException) cause;
        }
        throw new AssertionError("expected failure");
    }
}
