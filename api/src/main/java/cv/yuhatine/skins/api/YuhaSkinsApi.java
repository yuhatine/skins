package cv.yuhatine.skins.api;

/**
 * Entry point of the YuhaSkins public API.
 *
 * <p>On Paper, obtain it via Bukkit's {@code ServicesManager}:
 * {@code getServer().getServicesManager().load(YuhaSkinsApi.class)}.</p>
 */
public interface YuhaSkinsApi {

    SkinApi skins();

    /** Plugin version string, e.g. {@code 1.0.0}. */
    String version();
}
