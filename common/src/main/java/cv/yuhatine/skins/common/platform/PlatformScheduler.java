package cv.yuhatine.skins.common.platform;

/**
 * Platform scheduling abstraction. Implementations must run player-bound work on
 * the correct thread (entity scheduler on Paper/Folia, proxy thread on Velocity).
 */
public interface PlatformScheduler {

    /** Runs a task asynchronously (HTTP, JDBC, parsing). */
    void async(Runnable task);

    /**
     * Runs a task bound to the given entity/player. The entity argument must be a
     * platform entity (Bukkit {@code Entity} on Paper); implementations may fall
     * back to a global task when the entity is unavailable.
     */
    void entity(Object entity, Runnable task);

    /** Runs a task on the platform's global/main thread. */
    void global(Runnable task);

    boolean isFolia();
}
