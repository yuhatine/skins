package cv.yuhatine.skins.common.cache;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Bounded, time-expiring cache with single-flight loading.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>maximum size (LRU-ish eviction via access order);</li>
 *   <li>per-entry TTL, plus a separate, shorter TTL for negative (not found)
 *       results so failures do not stick around;</li>
 *   <li>{@link #getOrLoad} coalesces concurrent loaders for the same key into one
 *       future (no cache stampede).</li>
 * </ul>
 */
public final class AsyncTtlCache<K, V> {

    private record Entry<V>(V value, long expiresAtMillis) {
    }

    /** Marker stored for negative ("not found") results. */
    private static final Object NEGATIVE = new Object();

    private final Object lock = new Object();
    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(64, 0.75f, true);
    private final Map<K, CompletableFuture<V>> inFlight = new ConcurrentHashMap<>();

    private final long ttlMillis;
    private final long negativeTtlMillis;
    private final int maxSize;

    public AsyncTtlCache(long ttlMillis, long negativeTtlMillis, int maxSize) {
        if (ttlMillis <= 0 || negativeTtlMillis <= 0 || maxSize <= 0) {
            throw new IllegalArgumentException("ttl, negativeTtl and maxSize must be positive");
        }
        this.ttlMillis = ttlMillis;
        this.negativeTtlMillis = negativeTtlMillis;
        this.maxSize = maxSize;
    }

    public Optional<V> get(K key) {
        Object value = lookup(key);
        if (value == null || value == NEGATIVE) {
            return Optional.empty();
        }
        @SuppressWarnings("unchecked")
        V cast = (V) value;
        return Optional.of(cast);
    }

    /** Returns null when absent, {@link #NEGATIVE} when negatively cached, else the value. */
    private Object lookup(K key) {
        synchronized (lock) {
            Entry<V> entry = entries.get(key);
            if (entry == null) {
                return null;
            }
            if (System.currentTimeMillis() > entry.expiresAtMillis) {
                entries.remove(key);
                return null;
            }
            return entry.value;
        }
    }

    public void put(K key, V value) {
        if (value == null) {
            putNegative(key);
            return;
        }
        putValue(key, value, ttlMillis);
    }

    @SuppressWarnings("unchecked")
    public void putNegative(K key) {
        V marker = (V) NEGATIVE;
        putValue(key, marker, negativeTtlMillis);
    }

    private void putValue(K key, V value, long ttl) {
        synchronized (lock) {
            entries.put(key, new Entry<>(value, System.currentTimeMillis() + ttl));
            while (entries.size() > maxSize) {
                IteratorAware.removeFirst(entries);
            }
        }
    }

    public void invalidate(K key) {
        synchronized (lock) {
            entries.remove(key);
        }
    }

    public void clear() {
        synchronized (lock) {
            entries.clear();
        }
        inFlight.clear();
    }

    public int size() {
        synchronized (lock) {
            return entries.size();
        }
    }

    /**
     * Returns the cached value or loads it with a single coalesced future per key.
     * A failed loader future is never cached; it is surfaced to all waiters and
     * cleared so the next caller can retry.
     */
    public CompletableFuture<V> getOrLoad(K key, Function<K, CompletableFuture<V>> loader) {
        Object cached = lookup(key);
        if (cached != null) {
            if (cached == NEGATIVE) {
                return CompletableFuture.completedFuture(null);
            }
            @SuppressWarnings("unchecked")
            V value = (V) cached;
            return CompletableFuture.completedFuture(value);
        }
        CompletableFuture<V> future = new CompletableFuture<>();
        CompletableFuture<V> existing = inFlight.putIfAbsent(key, future);
        if (existing != null) {
            return existing;
        }
        try {
            loader.apply(key)
                    .whenComplete((value, error) -> {
                        inFlight.remove(key, future);
                        if (error != null) {
                            future.completeExceptionally(error);
                        } else if (value != null) {
                            put(key, value);
                            future.complete(value);
                        } else {
                            putNegative(key);
                            future.complete(null);
                        }
                    });
        } catch (Throwable error) {
            inFlight.remove(key, future);
            future.completeExceptionally(error);
        }
        return future;
    }

    private static final class IteratorAware {
        private static <K, V> void removeFirst(LinkedHashMap<K, V> map) {
            K first = map.keySet().iterator().next();
            map.remove(first);
        }
    }
}
