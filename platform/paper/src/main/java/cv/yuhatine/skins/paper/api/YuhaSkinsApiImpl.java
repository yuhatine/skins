package cv.yuhatine.skins.paper.api;

import cv.yuhatine.skins.api.SkinApi;
import cv.yuhatine.skins.api.YuhaSkinsApi;
import cv.yuhatine.skins.common.skin.SkinService;

/** Paper implementation of the public API, registered as a Bukkit service. */
public final class YuhaSkinsApiImpl implements YuhaSkinsApi {

    private final SkinService service;
    private final String version;

    public YuhaSkinsApiImpl(SkinService service, String version) {
        this.service = service;
        this.version = version;
    }

    @Override
    public SkinApi skins() {
        return service;
    }

    @Override
    public String version() {
        return version;
    }
}
