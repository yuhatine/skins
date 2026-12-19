package cv.yuhatine.skins.common.net;

/**
 * Simple monotonic request pacing helper used by the external API clients.
 *
 * <p>Clients call {@link #nextRequestAtMillis()} before sending and
 * {@link #registerRequest()} after sending; servers that advertise a delay (MineSkin
 * {@code rateLimit.next.relative}) feed it through {@link #updateFromServerDelay(long)}.</p>
 */
public final class RateLimiter {

    private final long intervalMillis;
    private long nextRequestAtMillis;

    public RateLimiter(long intervalMillis) {
        if (intervalMillis <= 0) {
            throw new IllegalArgumentException("interval must be positive");
        }
        this.intervalMillis = intervalMillis;
    }

    public synchronized long nextRequestAtMillis() {
        return nextRequestAtMillis;
    }

    public synchronized long delayUntilNextRequestMillis() {
        return Math.max(0L, nextRequestAtMillis - System.currentTimeMillis());
    }

    public synchronized void registerRequest() {
        long now = System.currentTimeMillis();
        long next = Math.max(nextRequestAtMillis, now) + intervalMillis;
        nextRequestAtMillis = next;
    }

    public synchronized void updateFromServerDelay(long relativeMillis) {
        if (relativeMillis <= 0) {
            return;
        }
        long candidate = System.currentTimeMillis() + relativeMillis;
        if (candidate > nextRequestAtMillis) {
            nextRequestAtMillis = candidate;
        }
    }

    public synchronized void reset() {
        nextRequestAtMillis = 0L;
    }
}
