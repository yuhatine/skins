package cv.yuhatine.skins.common.skin;

import com.sun.net.httpserver.HttpServer;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.api.SkinChangeCause;
import cv.yuhatine.skins.api.SkinChangeEvent;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class SkinServiceTest {

    private HttpServer server;
    private String baseUrl;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger profileCalls = new AtomicInteger();
    private volatile long delayMillis = 0;

    private InMemorySkinRepository repository;
    private SkinService service;
    private final List<SkinChangeEvent> events = new CopyOnWriteArrayList<>();
    private final List<String> applied = new CopyOnWriteArrayList<>();
    private final List<UUID> cleared = new CopyOnWriteArrayList<>();

    private static final String UUID_HEX = "069a79f444e94726a5befca90e38aaf5";
    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private static String base64(String json) {
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String textureJson(String url, String model) {
        String metadata = model == null ? "" : ",\"metadata\":{\"model\":\"" + model + "\"}";
        return "{\"timestamp\":1,\"profileId\":\"" + UUID_HEX + "\",\"textures\":{\"SKIN\":{\"url\":\""
                + url + "\"" + metadata + "}}}";
    }

    private String textureValue() {
        return base64(textureJson("http://textures.minecraft.net/texture/abc123", null));
    }

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + path + (body.isEmpty() ? "" : " " + body));
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            int status;
            String response;
            if (path.equalsIgnoreCase("/users/profiles/minecraft/notch")) {
                status = 200;
                response = "{\"id\":\"" + UUID_HEX + "\",\"name\":\"Notch\"}";
            } else if (path.equalsIgnoreCase("/users/profiles/minecraft/nobody")) {
                status = 404;
                response = "{\"errorMessage\":\"not found\"}";
            } else if (path.equals("/session/minecraft/profile/" + UUID_HEX)) {
                profileCalls.incrementAndGet();
                status = 200;
                response = "{\"id\":\"" + UUID_HEX + "\",\"properties\":[{\"name\":\"textures\",\"value\":\""
                        + textureValue() + "\",\"signature\":\"c2lnbmF0dXJl\"}]}";
            } else if (path.equals("/v2/queue")) {
                status = 200;
                response = "{\"success\":true,\"skin\":{\"texture\":{\"data\":{\"value\":\"" + textureValue()
                        + "\",\"signature\":\"bWluZXNraW4=\"}},\"duplicate\":false},\"rateLimit\":{\"next\":{\"relative\":0}}}";
            } else {
                status = 404;
                response = "{\"error\":\"not found\"}";
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        repository = new InMemorySkinRepository();
        HttpJsonClient http = new HttpJsonClient(Duration.ofSeconds(2));
        MojangClient mojang = new MojangClient(http, baseUrl, baseUrl, baseUrl, "YuhaSkins/test",
                new RateLimiter(1L), Duration.ofSeconds(2));
        MineSkinClient mineSkin = new MineSkinClient(http, baseUrl, null, "YuhaSkins/test",
                new RateLimiter(1L), Duration.ofSeconds(2), Duration.ofMillis(10), Duration.ofSeconds(2));
        SkinApplyTarget target = new SkinApplyTarget() {
            @Override
            public void apply(UUID player, SkinTexture texture, long revision, SkinChangeCause cause) {
                applied.add(player + ":" + revision + ":" + texture.shortHash() + ":" + cause);
            }

            @Override
            public void clear(UUID player) {
                cleared.add(player);
            }
        };
        service = new SkinService(repository, mojang, mineSkin, new SkinCaches(SkinCaches.Settings.defaults()),
                new SkinUrlValidator(), Runnable::run, target, events::add, java.util.Set.of());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void applyUsernameAppliesPersistsAndCaches() throws Exception {
        SkinApplyResult result = service.applyUsername(PLAYER, "Notch").get(5, TimeUnit.SECONDS);
        assertThat(result).isEqualTo(SkinApplyResult.APPLIED);
        assertThat(applied).hasSize(1);
        assertThat(applied.get(0)).contains(":1:").contains("USER_USERNAME");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).source()).isEqualTo(SkinSourceType.MOJANG);

        SkinSelection selection = repository.findSelection(PLAYER).get(5, TimeUnit.SECONDS).orElseThrow();
        assertThat(selection.revision()).isEqualTo(1L);
        assertThat(selection.sourceValue()).isEqualTo("Notch");

        int callsBefore = requests.size();
        service.applyUsername(PLAYER, "notch").get(5, TimeUnit.SECONDS);
        assertThat(requests.size()).isEqualTo(callsBefore); // name + profile caches both hit
        assertThat(applied).hasSize(2);
        assertThat(applied.get(1)).contains(":2:");
    }

    @Test
    void unknownUsernameReportsNotFoundAndIsNegativelyCached() {
        assertThat(failureReason(service.applyUsername(PLAYER, "Nobody")))
                .isEqualTo(SkinApiException.Reason.PLAYER_NOT_FOUND);
        int calls = requests.size();
        assertThat(failureReason(service.applyUsername(PLAYER, "Nobody")))
                .isEqualTo(SkinApiException.Reason.PLAYER_NOT_FOUND);
        assertThat(requests.size()).isEqualTo(calls);
        assertThat(applied).isEmpty();
    }

    @Test
    void invalidUsernameNeverTouchesNetwork() {
        assertThat(failureReason(service.applyUsername(PLAYER, "bad name")))
                .isEqualTo(SkinApiException.Reason.INVALID_USERNAME);
        assertThat(requests).isEmpty();
    }

    @Test
    void applyUrlGeneratesStoresAndCaches() throws Exception {
        SkinApplyResult result = service.applyUrl(PLAYER, "https://example.com/skin.png").get(5, TimeUnit.SECONDS);
        assertThat(result).isEqualTo(SkinApplyResult.APPLIED);
        int calls = requests.size();
        assertThat(calls).isEqualTo(1);
        service.applyUrl(PLAYER, "https://example.com/skin.png").get(5, TimeUnit.SECONDS);
        assertThat(requests.size()).isEqualTo(1); // url texture cache hit
        assertThat(events.get(1).source()).isEqualTo(SkinSourceType.MINESKIN_URL);
    }

    @Test
    void unsafeUrlsAreRejectedBeforeAnyRequest() {
        assertThat(failureReason(service.applyUrl(PLAYER, "http://example.com/skin.png")))
                .isEqualTo(SkinApiException.Reason.INVALID_URL);
        assertThat(failureReason(service.applyUrl(PLAYER, "https://127.0.0.1/skin.png")))
                .isEqualTo(SkinApiException.Reason.URL_NOT_ALLOWED);
        assertThat(failureReason(service.applyUrl(PLAYER, "https://localhost/skin.png")))
                .isEqualTo(SkinApiException.Reason.URL_NOT_ALLOWED);
        assertThat(requests).isEmpty();
    }

    @Test
    void secondRequestWhileOneIsInFlightIsRejected() throws Exception {
        delayMillis = 250;
        CompletableFuture<SkinApplyResult> first = service.applyUrl(PLAYER, "https://example.com/skin.png");
        Thread.sleep(40);
        assertThat(failureReason(service.applyUsername(PLAYER, "Notch")))
                .isEqualTo(SkinApiException.Reason.REQUEST_IN_PROGRESS);
        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
        assertThat(requests).hasSize(1);
    }

    @Test
    void joinSyncAppliesOnlyNewerRevisions() throws Exception {
        assertThat(service.syncOnJoin(PLAYER).get(5, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.NO_SELECTION);

        SkinTexture texture = new SkinTexture(textureValue(), "sig", "hash-1", cv.yuhatine.skins.api.SkinModel.CLASSIC,
                "https://textures.minecraft.net/texture/abc123");
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", texture).get(5, TimeUnit.SECONDS); // rev 1
        assertThat(service.syncOnJoin(PLAYER).get(5, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
        assertThat(service.syncOnJoin(PLAYER).get(5, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.UNCHANGED);

        // Another server changes the selection: revision 2 must be applied.
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", texture).get(5, TimeUnit.SECONDS);
        assertThat(service.syncOnJoin(PLAYER).get(5, TimeUnit.SECONDS)).isEqualTo(SkinApplyResult.APPLIED);
        assertThat(applied).hasSize(2);
        assertThat(applied.get(1)).contains(":2:").contains("JOIN_SYNC");
    }

    @Test
    void clearRemovesSelectionAndNotifiesTarget() throws Exception {
        service.applyUsername(PLAYER, "Notch").get(5, TimeUnit.SECONDS);
        service.clear(PLAYER).get(5, TimeUnit.SECONDS);
        assertThat(repository.findSelection(PLAYER).get(5, TimeUnit.SECONDS)).isEmpty();
        assertThat(cleared).containsExactly(PLAYER);
        assertThat(service.appliedRevision(PLAYER)).isEmpty();
    }

    @Test
    void librarySaveListAndDelete() throws Exception {
        assertThat(failureReason(service.saveToLibrary(PLAYER, "first")))
                .isEqualTo(SkinApiException.Reason.NO_SELECTION);
        service.applyUsername(PLAYER, "Notch").get(5, TimeUnit.SECONDS);

        SkinLibraryEntry entry = service.saveToLibrary(PLAYER, "first").get(5, TimeUnit.SECONDS);
        assertThat(entry.name()).isEqualTo("first");
        assertThat(entry.source()).isEqualTo(SkinSourceType.MOJANG);
        assertThat(failureReason(service.saveToLibrary(PLAYER, "first")))
                .isEqualTo(SkinApiException.Reason.LIBRARY_ENTRY_EXISTS);

        for (int i = 2; i <= 5; i++) {
            service.saveToLibrary(PLAYER, "skin" + i).get(5, TimeUnit.SECONDS);
        }
        SkinLibraryPage page0 = service.libraryPage(PLAYER, 0, 2).get(5, TimeUnit.SECONDS);
        SkinLibraryPage page2 = service.libraryPage(PLAYER, 2, 2).get(5, TimeUnit.SECONDS);
        SkinLibraryPage beyond = service.libraryPage(PLAYER, 99, 2).get(5, TimeUnit.SECONDS);
        assertThat(page0.entries()).hasSize(2);
        assertThat(page0.totalEntries()).isEqualTo(5);
        assertThat(page0.totalPages()).isEqualTo(3);
        assertThat(page2.entries()).hasSize(1);
        assertThat(beyond.page()).isEqualTo(2);
        List<String> names = new ArrayList<>();
        page0.entries().forEach(e -> names.add(e.name()));
        assertThat(names).containsExactly("skin5", "skin4");

        service.deleteFromLibrary(PLAYER, "first").get(5, TimeUnit.SECONDS);
        assertThat(failureReason(service.deleteFromLibrary(PLAYER, "first")))
                .isEqualTo(SkinApiException.Reason.LIBRARY_ENTRY_NOT_FOUND);
        assertThat(service.libraryPage(PLAYER, 0, 10).get(5, TimeUnit.SECONDS).totalEntries()).isEqualTo(4);
    }

    private static SkinApiException failure(java.util.concurrent.Callable<?> callable) {
        try {
            callable.call();
        } catch (Exception error) {
            return asApiException(error);
        }
        throw new AssertionError("expected failure");
    }

    private static SkinApiException failure(java.util.concurrent.CompletableFuture<?> future) {
        try {
            future.get(5, TimeUnit.SECONDS);
        } catch (Exception error) {
            return asApiException(error);
        }
        throw new AssertionError("expected failure");
    }

    private static SkinApiException asApiException(Exception error) {
        Throwable cause = error;
        while (cause instanceof CompletionException || cause instanceof ExecutionException) {
            cause = cause.getCause();
        }
        assertThat(cause).isInstanceOf(SkinApiException.class);
        return (SkinApiException) cause;
    }

    private static SkinApiException.Reason failureReason(java.util.concurrent.Callable<?> callable) {
        return failure(callable).reason();
    }

    private static SkinApiException.Reason failureReason(java.util.concurrent.CompletableFuture<?> future) {
        return failure(future).reason();
    }
}
