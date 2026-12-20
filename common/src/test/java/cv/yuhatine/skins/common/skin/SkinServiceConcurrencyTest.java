package cv.yuhatine.skins.common.skin;

import com.sun.net.httpserver.HttpExchange;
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
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Remediation R2 regression tests: the per-player single-flight reservation must be
 * atomic, must release on success/failure/synchronous-throw, and must never let an
 * old completion remove a newer reservation. All tests use latches — no timing races.
 */
class SkinServiceConcurrencyTest {

    private static final UUID PLAYER = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER = UUID.fromString("44444444-4444-4444-4444-444444444444");

    private HttpServer server;
    private CountDownLatch mineSkinGate = new CountDownLatch(1);
    private SkinService service;
    private InMemorySkinRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        server = stubMineSkinServer();
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        repository = new InMemorySkinRepository();
        HttpJsonClient http = new HttpJsonClient(Duration.ofSeconds(2));
        MojangClient mojang = new MojangClient(http, baseUrl, baseUrl, baseUrl, "YuhaSkins/test",
                new RateLimiter(1L), Duration.ofSeconds(2));
        MineSkinClient mineSkin = new MineSkinClient(http, baseUrl, null, "YuhaSkins/test",
                new RateLimiter(1L), Duration.ofSeconds(2), Duration.ofMillis(10), Duration.ofSeconds(2));
        // Hermetic DNS: no real network access in this test.
        SkinUrlValidator validator = new SkinUrlValidator(host -> new java.net.InetAddress[]{
                java.net.InetAddress.getByName("93.184.216.34")});
        service = new SkinService(repository, mojang, mineSkin, new SkinCaches(SkinCaches.Settings.defaults()),
                validator, Runnable::run, new NoopApplyTarget(), event -> { }, java.util.Set.of());
    }

    @AfterEach
    void tearDown() {
        mineSkinGate.countDown();
        server.stop(0);
    }

    /** MineSkin stub whose response is gated by {@link #mineSkinGate}. */
    private HttpServer stubMineSkinServer() throws Exception {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
        httpServer.createContext("/v2/queue", (HttpExchange exchange) -> {
            try {
                mineSkinGate.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted at the MineSkin gate", interrupted);
            }
            String value = TexturePropertyParserTestSupport.encodedTexture();
            byte[] body = ("{\"success\":true,\"skin\":{\"texture\":{\"data\":{\"value\":\"" + value
                    + "\",\"signature\":\"c2ln\"}}},\"rateLimit\":{\"next\":{\"relative\":0}}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        return httpServer;
    }

    private static final class NoopApplyTarget implements SkinApplyTarget {
        @Override
        public void apply(UUID player, cv.yuhatine.skins.api.SkinTexture texture, long revision,
                          cv.yuhatine.skins.api.SkinChangeCause cause) {
        }

        @Override
        public void clear(UUID player) {
        }
    }

    /** Repository whose delete throws synchronously (for the sync-throw release test). */
    private static final class SyncThrowingRepository extends InMemorySkinRepository {
        @Override
        public CompletableFuture<Void> deleteLibraryEntry(UUID player, String name) {
            throw new IllegalStateException("synchronous storage failure");
        }
    }

    // --------------------------------------------------- reservation semantics

    @Test
    void claimIsAtomicAndABusyPlayerYieldsNoSlot() {
        CompletableFuture<Void> first = service.claimReservation(PLAYER);
        assertThat(first).isNotNull();
        assertThat(service.claimReservation(PLAYER)).isNull();
        service.releaseReservation(PLAYER, first);
        assertThat(service.claimReservation(PLAYER)).isNotNull();
    }

    @Test
    void aCompletedSlotCanBeTakenOverButAStaleReleaseCannotRemoveANewerReservation() {
        CompletableFuture<Void> old = service.claimReservation(PLAYER);
        assertThat(old).isNotNull();

        // Simulate the window between "operation completed" and "release executed":
        // the slot is done but still mapped, and a new claim takes it over.
        old.complete(null);
        CompletableFuture<Void> newer = service.claimReservation(PLAYER);
        assertThat(newer).isNotNull().isNotSameAs(old);

        // The old operation's release must not remove the newer reservation.
        service.releaseReservation(PLAYER, old);
        assertThat(service.claimReservation(PLAYER)).isNull();

        // Releasing the newer slot frees the player again.
        service.releaseReservation(PLAYER, newer);
        assertThat(service.claimReservation(PLAYER)).isNotNull();
    }

    // ------------------------------------------------------- public API paths

    @Test
    void twoSimultaneousRequestsForOnePlayerRunExactlyOneOperation() throws Exception {
        CompletableFuture<SkinApplyResult> first = service.applyUrl(PLAYER, "https://example.com/skin.png");
        assertThat(first.isDone()).isFalse();

        assertThat(failureReason(service.applyUrl(PLAYER, "https://example.com/skin.png")))
                .isEqualTo(SkinApiException.Reason.REQUEST_IN_PROGRESS);

        mineSkinGate.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);

        // Reservation released: a follow-up request is accepted.
        mineSkinGate = new CountDownLatch(0);
        CompletableFuture<SkinApplyResult> second = service.applyUrl(PLAYER, "https://example.com/skin.png");
        assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
    }

    @Test
    void requestsForDifferentPlayersProceedIndependently() throws Exception {
        CompletableFuture<SkinApplyResult> forPlayer = service.applyUrl(PLAYER, "https://example.com/a.png");
        CompletableFuture<SkinApplyResult> forOther = service.applyUrl(OTHER, "https://example.com/b.png");

        assertThat(forPlayer.isDone()).isFalse();
        assertThat(forOther.isDone()).isFalse();

        mineSkinGate.countDown();
        assertThat(forPlayer.get(10, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
        assertThat(forOther.get(10, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
    }

    @Test
    void reservationIsReleasedAfterAFailingOperation() throws Exception {
        mineSkinGate.countDown();
        // Unknown-host style failure: the stub server answers 404 for this path.
        assertThat(failureReason(service.applyUrl(PLAYER, "https://unreachable.invalid-host.example/skin.png")))
                .isEqualTo(SkinApiException.Reason.URL_NOT_ALLOWED);

        CompletableFuture<SkinApplyResult> next = service.applyUrl(PLAYER, "https://example.com/ok.png");
        assertThat(next.get(10, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
    }

    @Test
    void synchronousActionFailureReleasesTheReservation() throws Exception {
        SkinService throwing = new SkinService(new SyncThrowingRepository(),
                new MojangClient(new HttpJsonClient(Duration.ofSeconds(2)), "YuhaSkins/test"),
                new MineSkinClient(new HttpJsonClient(Duration.ofSeconds(2)), "http://127.0.0.1:1", null,
                        "YuhaSkins/test", new RateLimiter(1L), Duration.ofSeconds(1), Duration.ofMillis(5),
                        Duration.ofSeconds(1)),
                new SkinCaches(SkinCaches.Settings.defaults()), new SkinUrlValidator(
                        host -> new java.net.InetAddress[]{java.net.InetAddress.getByName("93.184.216.34")}),
                Runnable::run, new NoopApplyTarget(), event -> { }, java.util.Set.of());

        UUID player = UUID.fromString("55555555-5555-5555-5555-555555555555");
        // deleteLibraryEntry throws synchronously inside the single-flight action.
        assertThat(failureReason(throwing.deleteFromLibrary(player, "anything")))
                .isEqualTo(SkinApiException.Reason.INTERNAL);

        // The reservation was released: a follow-up operation is accepted.
        assertThat(throwing.clear(player).get(10, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void forgetPlayerDuringAnInFlightOperationDoesNotBreakTheReservation() throws Exception {
        CompletableFuture<SkinApplyResult> pending = service.applyUrl(PLAYER, "https://example.com/skin.png");
        assertThat(pending.isDone()).isFalse();

        service.forgetPlayer(PLAYER);

        // The in-flight operation still owns the slot: no overlapping request.
        assertThat(failureReason(service.applyUrl(PLAYER, "https://example.com/skin.png")))
                .isEqualTo(SkinApiException.Reason.REQUEST_IN_PROGRESS);

        mineSkinGate.countDown();
        assertThat(pending.get(10, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);

        // And the slot is released afterwards.
        mineSkinGate = new CountDownLatch(0);
        assertThat(service.applyUrl(PLAYER, "https://example.com/skin.png").get(10, TimeUnit.SECONDS))
                .isEqualTo(SkinApplyResult.APPLIED);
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
}
