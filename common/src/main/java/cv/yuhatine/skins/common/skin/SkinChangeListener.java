package cv.yuhatine.skins.common.skin;

import cv.yuhatine.skins.api.SkinChangeEvent;

/** Listener for durable skin selection changes. Must not block. */
@FunctionalInterface
public interface SkinChangeListener {
    void onSkinChanged(SkinChangeEvent event);
}
