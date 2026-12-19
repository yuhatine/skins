package cv.yuhatine.skins.common.skin;

import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.cache.AsyncTtlCache;

import java.util.UUID;

/**
 * All in-memory caches used by the skin service. Every cache is bounded and
 * time-expiring; none is persisted.
 */
public final class SkinCaches {

    /** Cache settings (milliseconds / entry counts), sourced from cache.yml. */
    public record Settings(long profileTtlMillis, long negativeTtlMillis, int profileMaxSize,
                           long urlTtlMillis, int urlMaxSize,
                           long selectionTtlMillis, int selectionMaxSize) {

        public static Settings defaults() {
            return new Settings(6 * 60 * 60 * 1000L, 2 * 60 * 1000L, 10_000,
                    24 * 60 * 60 * 1000L, 2_000,
                    30 * 60 * 1000L, 5_000);
        }
    }

    private final AsyncTtlCache<String, UUID> nameToUuid;
    private final AsyncTtlCache<UUID, SkinTexture> profileTextures;
    private final AsyncTtlCache<String, SkinTexture> urlTextures;
    private final AsyncTtlCache<UUID, SkinTexture> selectionCache;

    public SkinCaches(Settings settings) {
        this.nameToUuid = new AsyncTtlCache<>(
                settings.profileTtlMillis(), settings.negativeTtlMillis(), settings.profileMaxSize());
        this.profileTextures = new AsyncTtlCache<>(
                settings.profileTtlMillis(), settings.negativeTtlMillis(), settings.profileMaxSize());
        this.urlTextures = new AsyncTtlCache<>(
                settings.urlTtlMillis(), settings.negativeTtlMillis(), settings.urlMaxSize());
        this.selectionCache = new AsyncTtlCache<>(
                settings.selectionTtlMillis(), settings.negativeTtlMillis(), settings.selectionMaxSize());
    }

    public AsyncTtlCache<String, UUID> nameToUuid() {
        return nameToUuid;
    }

    public AsyncTtlCache<UUID, SkinTexture> profileTextures() {
        return profileTextures;
    }

    public AsyncTtlCache<String, SkinTexture> urlTextures() {
        return urlTextures;
    }

    public AsyncTtlCache<UUID, SkinTexture> selectionCache() {
        return selectionCache;
    }

    public void clearAll() {
        nameToUuid.clear();
        profileTextures.clear();
        urlTextures.clear();
        selectionCache.clear();
    }

    public String sizes() {
        return "nameToUuid=" + nameToUuid.size()
                + ", profiles=" + profileTextures.size()
                + ", urlTextures=" + urlTextures.size()
                + ", selections=" + selectionCache.size();
    }
}
