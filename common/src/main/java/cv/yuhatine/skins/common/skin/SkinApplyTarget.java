package cv.yuhatine.skins.common.skin;

import cv.yuhatine.skins.api.SkinChangeCause;
import cv.yuhatine.skins.api.SkinTexture;

import java.util.UUID;

/**
 * Platform callback invoked on the platform's player-bound executor (entity
 * scheduler on Paper/Folia, proxy thread on Velocity).
 */
public interface SkinApplyTarget {

    /** Applies {@code texture} to the online player. Must check that the player is still online. */
    void apply(UUID player, SkinTexture texture, long revision, SkinChangeCause cause);

    /** Called when the player's selection was cleared. */
    void clear(UUID player);
}
