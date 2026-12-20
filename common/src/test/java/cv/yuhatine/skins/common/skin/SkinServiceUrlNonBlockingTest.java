package cv.yuhatine.skins.common.skin;

import com.sun.net.httpserver.HttpServer;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.common.net.HttpJsonClient;
import cv.yuhatine.skins.common.net.MineSkinClient;
import cv.yuhatine.skins.common.net.MojangClient;
import cv.yuhatine.skins.common.net.RateLimiter;
import cv.yuhatine.skins.common.validate.SkinUrlValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Remediation R1 regression: URL validation (DNS) must never block the calling
 * thread — the public API returns a pending future while DNS resolution runs on the
 * dedicated DNS executor.
 */
class SkinServiceUrlNonBlockingTest {

    private static final UUID PLAYER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private HttpServer server;
    private CountDownLatch dnsGate = new CountDownLatch(1);
    private SkinService service;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(2));
        server.createContext("/v2/queue", exchange -> {
            byte[] body = ("{\"success\":true,\"skin\":{\"texture\":{\"data\":{\"value\":\""
                    + TexturePropertyParserTestSupport.encodedTexture()
                    + "\",\"signature\":\"c2ln\"}}},\"rateLimit\":{\"next\":{\"relative\":0}}}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        HttpJsonClient http = new HttpJsonClient(Duration.ofSeconds(2));
        MojangClient mojang = new MojangClient(http, baseUrl, baseUrl, baseUrl, "YuhaSkins/test",
                new RateLimiter(1L), Duration.ofSeconds(2));
        MineSkinClient mineSkin = new MineSkinClient(http, baseUrl, null, "YuhaSkins/test",
                new RateLimiter(1L), Duration.ofSeconds(2), Duration.ofMillis(10), Duration.ofSeconds(2));

        // DNS resolution blocks until the test releases the gate.
        CountDownLatch gate = dnsGate;
        SkinUrlValidator validator = new SkinUrlValidator(host -> {
            try {
                gate.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted at the DNS gate", interrupted);
            }
            return new InetAddress[]{InetAddress.getByName("10.9.8.7")}; // private: must be rejected
        });

        service = new SkinService(new InMemorySkinRepository(), mojang, mineSkin,
                new SkinCaches(SkinCaches.Settings.defaults()), validator,
                Runnable::run, new NoopApplyTarget(), event -> { }, java.util.Set.of());
    }

    @AfterEach
    void tearDown() {
        dnsGate.countDown();
        server.stop(0);
    }

    @Test
    void applyUrlReturnsImmediatelyWhileDnsIsPending() throws Exception {
        long start = System.nanoTime();
        CompletableFuture<SkinApplyResult> future = service.applyUrl(PLAYER, "https://example.com/skin.png");
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        // The call must not have waited for DNS.
        assertThat(elapsedMillis).isLessThan(300L);
        assertThat(future.isDone()).isFalse();

        // While DNS is pending a second request is rejected by the single-flight
        // reservation (remediation R2 behaviour, verified together here).
        assertThat(failureReason(service.applyUrl(PLAYER, "https://example.com/skin.png")))
                .isEqualTo(SkinApiException.Reason.REQUEST_IN_PROGRESS);

        // Release DNS: the resolver returns a private address → typed SSRF rejection.
        dnsGate.countDown();
        try {
            future.get(10, TimeUnit.SECONDS);
            throw new AssertionError("expected the private-address URL to be rejected");
        } catch (java.util.concurrent.ExecutionException error) {
            assertThat(error.getCause()).isInstanceOf(SkinApiException.class);
            assertThat(((SkinApiException) error.getCause()).reason())
                    .isEqualTo(SkinApiException.Reason.URL_NOT_ALLOWED);
        }
    }

    private static SkinApiException.Reason failureReason(CompletableFuture<?> future) {
        try {
            future.get(10, TimeUnit.SECONDS);
        } catch (Exception error) {
            Throwable cause = error;
            while (cause.getCause() != null && !(cause instanceof SkinApiException)) {
                cause = cause.getCause();
            }
            assertThat(cause).isInstanceOf(SkinApiException.class);
            return ((SkinApiException) cause).reason();
        }
        throw new AssertionError("expected failure");
    }

    private static final class NoopApplyTarget implements cv.yuhatine.skins.common.skin.SkinApplyTarget {
        @Override
        public void apply(UUID player, cv.yuhatine.skins.api.SkinTexture texture, long revision,
                          cv.yuhatine.skins.api.SkinChangeCause cause) {
        }

        @Override
        public void clear(UUID player) {
        }
    }
}
