package cv.yuhatine.skins.common.cache;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncTtlCacheTest {

    @Test
    void storesRetrievesAndEvictsBySize() {
        AsyncTtlCache<String, String> cache = new AsyncTtlCache<>(60_000L, 60_000L, 3);
        cache.put("a", "1");
        cache.put("b", "2");
        cache.put("c", "3");
        assertThat(cache.get("a")).contains("1");
        cache.put("d", "4");
        assertThat(cache.size()).isEqualTo(3);
        assertThat(cache.get("b")).isEmpty(); // "a" was accessed last, "b" evicted first
    }

    @Test
    void expiresAfterTtl() throws Exception {
        AsyncTtlCache<String, String> cache = new AsyncTtlCache<>(80L, 80L, 10);
        cache.put("k", "v");
        assertThat(cache.get("k")).contains("v");
        Thread.sleep(150L);
        assertThat(cache.get("k")).isEmpty();
    }

    @Test
    void negativeEntriesExpireFaster() throws Exception {
        AsyncTtlCache<String, String> cache = new AsyncTtlCache<>(10_000L, 60L, 10);
        cache.putNegative("missing");
        assertThat(cache.get("missing")).isEmpty();
        Thread.sleep(150L);
        assertThat(cache.get("missing")).isEmpty();
    }

    @Test
    void singleFlightCoalescesConcurrentLoaders() throws Exception {
        AsyncTtlCache<String, String> cache = new AsyncTtlCache<>(60_000L, 60_000L, 10);
        AtomicInteger loads = new AtomicInteger();
        CompletableFuture<String> first = cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            CompletableFuture<String> future = new CompletableFuture<>();
            new Thread(() -> {
                try {
                    Thread.sleep(120L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                future.complete("loaded");
            }).start();
            return future;
        });
        CompletableFuture<String> second = cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            return CompletableFuture.completedFuture("other");
        });

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("loaded");
        assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("loaded");
        assertThat(loads.get()).isEqualTo(1);
        assertThat(cache.get("k")).contains("loaded");
    }

    @Test
    void failedLoadsAreNotCached() throws Exception {
        AsyncTtlCache<String, String> cache = new AsyncTtlCache<>(60_000L, 60_000L, 10);
        CompletableFuture<String> failed = cache.getOrLoad("k", key ->
                CompletableFuture.failedFuture(new IllegalStateException("boom")));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> failed.get(5, TimeUnit.SECONDS))
                .hasRootCauseInstanceOf(IllegalStateException.class);
        assertThat(cache.get("k")).isEmpty();

        CompletableFuture<String> retried = cache.getOrLoad("k", key ->
                CompletableFuture.completedFuture("recovered"));
        assertThat(retried.get(5, TimeUnit.SECONDS)).isEqualTo("recovered");
    }
}
