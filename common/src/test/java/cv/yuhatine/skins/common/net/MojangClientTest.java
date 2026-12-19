package cv.yuhatine.skins.common.net;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinModel;
import cv.yuhatine.skins.api.SkinTexture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;

class MojangClientTest {

    private StubHttpServer server;
    private MojangClient client;

    @BeforeEach
    void setUp() throws Exception {
        server = new StubHttpServer();
        HttpJsonClient http = new HttpJsonClient(Duration.ofSeconds(2));
        client = new MojangClient(http, server.baseUrl(), server.baseUrl(), server.baseUrl(),
                "YuhaSkins/1.0.0 (test)", new RateLimiter(1L), Duration.ofSeconds(2));
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void resolvesUsernameToUuid() throws Exception {
        server.on("/users/profiles/minecraft/Notch",
                request -> StubHttpServer.Response.json(200,
                        "{\"id\":\"069a79f444e94726a5befca90e38aaf5\",\"name\":\"Notch\"}"));

        UUID uuid = client.nameToUuid("Notch").get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(uuid).isEqualTo(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"));
        assertThat(server.requestCount("/users/profiles/minecraft/Notch")).isEqualTo(1);
    }

    @Test
    void mapsUnknownUsername() {
        server.on("/users/profiles/minecraft/nobody",
                request -> StubHttpServer.Response.json(404, "{\"errorMessage\":\"Not found\"}"));
        assertThat(failureReason(client.nameToUuid("nobody")))
                .isEqualTo(SkinApiException.Reason.PLAYER_NOT_FOUND);
    }

    @Test
    void rejectsMalformedUsernameWithoutNetworkCall() {
        assertThat(failureReason(client.nameToUuid("bad name!")))
                .isEqualTo(SkinApiException.Reason.INVALID_USERNAME);
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void mapsRateLimitToTypedError() {
        server.on("/users/profiles/minecraft/Notch", request -> new StubHttpServer.Response(429, "",
                java.util.Map.of("x-minecraft-rate-limit-result", "OVER_LIMIT")));
        SkinApiException error = failure(client.nameToUuid("Notch"));
        assertThat(error.reason()).isEqualTo(SkinApiException.Reason.RATE_LIMITED);
        assertThat(error.retryAfterSeconds()).isPositive();
    }

    @Test
    void mapsServerErrorsToServiceUnavailable() {
        server.on("/users/profiles/minecraft/Notch", request -> StubHttpServer.Response.json(500, ""));
        assertThat(failureReason(client.nameToUuid("Notch")))
                .isEqualTo(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE);
    }

    @Test
    void parsesSignedProfileTextures() throws Exception {
        String json = TextureTestSupport.textureJson("http://textures.minecraft.net/texture/abc123def", "slim");
        String value = TextureTestSupport.encode(json);
        server.on("/session/minecraft/profile/069a79f444e94726a5befca90e38aaf5",
                request -> StubHttpServer.Response.json(200,
                        "{\"id\":\"069a79f444e94726a5befca90e38aaf5\",\"properties\":[{"
                                + "\"name\":\"textures\",\"value\":\"" + value + "\",\"signature\":\"c2ln\"}]}"));

        SkinTexture texture = client.profileTextures(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"))
                .get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(texture.value()).isEqualTo(value);
        assertThat(texture.signature()).isEqualTo("c2ln");
        assertThat(texture.model()).isEqualTo(SkinModel.SLIM);
        assertThat(texture.textureUrl()).isEqualTo("https://textures.minecraft.net/texture/abc123def");
    }

    @Test
    void rejectsUnsignedProfileTextures() {
        String json = TextureTestSupport.textureJson("https://textures.minecraft.net/texture/abc", null);
        server.on("/session/minecraft/profile/069a79f444e94726a5befca90e38aaf5",
                request -> StubHttpServer.Response.json(200,
                        "{\"id\":\"069a79f444e94726a5befca90e38aaf5\",\"properties\":[{"
                                + "\"name\":\"textures\",\"value\":\"" + TextureTestSupport.encode(json) + "\"}]}"));
        assertThat(failureReason(client.profileTextures(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"))))
                .isEqualTo(SkinApiException.Reason.INVALID_TEXTURE);
    }

    @Test
    void mapsMissingProfileToNotFound() {
        server.on("/session/minecraft/profile/069a79f444e94726a5befca90e38aaf5",
                request -> new StubHttpServer.Response(204, "", java.util.Map.of()));
        assertThat(failureReason(client.profileTextures(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"))))
                .isEqualTo(SkinApiException.Reason.PLAYER_NOT_FOUND);
    }

    @Test
    void networkFailureIsServiceUnavailable() {
        MojangClient unreachable = new MojangClient(new HttpJsonClient(Duration.ofMillis(200)),
                "http://127.0.0.1:1", "http://127.0.0.1:1", "http://127.0.0.1:1",
                "YuhaSkins/1.0.0 (test)", new RateLimiter(1L), Duration.ofMillis(300));
        assertThat(failureReason(unreachable.nameToUuid("Notch")))
                .isEqualTo(SkinApiException.Reason.SKIN_SERVICE_UNAVAILABLE);
    }

    private static SkinApiException failure(java.util.concurrent.CompletableFuture<?> future) {
        try {
            future.get(10, java.util.concurrent.TimeUnit.SECONDS);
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

    private static SkinApiException.Reason failureReason(java.util.concurrent.CompletableFuture<?> future) {
        return failure(future).reason();
    }
}
