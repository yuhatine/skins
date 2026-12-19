package cv.yuhatine.skins.paper.hook;

import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.common.skin.SkinService;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.UUID;
import java.util.function.Function;

/**
 * PlaceholderAPI expansion (soft dependency; registered only when PlaceholderAPI
 * is installed). Reads from the in-memory caches only — it never triggers HTTP or
 * database work, so it is safe to call from chat/-scoreboard rendering.
 */
public final class PlaceholderHook extends PlaceholderExpansion {

    private final SkinService service;
    private final Function<UUID, Long> libraryCount;

    public PlaceholderHook(SkinService service, Function<UUID, Long> libraryCount) {
        this.service = service;
        this.libraryCount = libraryCount;
    }

    public static boolean isAvailable() {
        try {
            Class.forName("me.clip.placeholderapi.expansion.PlaceholderExpansion");
            return true;
        } catch (Throwable missing) {
            return false;
        }
    }

    @Override
    public String getIdentifier() {
        return "yuhaskins";
    }

    @Override
    public String getAuthor() {
        return "Yuhatine, OC";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public boolean persist() {
        return true; // registered from our own jar, not from the eCloud
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null || params == null) {
            return "";
        }
        UUID id = player.getUniqueId();
        return switch (params.toLowerCase(java.util.Locale.ROOT)) {
            case "player_skin" -> selection(id).map(skin -> MenusLike.sourceLabel(skin.source())).orElse("none");
            case "player_skin_source" -> selection(id).map(skin -> skin.source().name()).orElse("NONE");
            case "skin_name" -> selection(id).map(skin -> skin.sourceValue() == null ? "" : skin.sourceValue())
                    .orElse("");
            case "skin_owner" -> selection(id).map(skin -> skin.sourceValue() == null ? "" : skin.sourceValue())
                    .orElse("");
            case "skin_model" -> selection(id).map(skin -> skin.texture().model().name()).orElse("");
            case "skin_revision" -> selection(id).map(skin -> String.valueOf(skin.revision())).orElse("0");
            case "saved_skins" -> String.valueOf(libraryCount.apply(id));
            default -> "";
        };
    }

    private java.util.Optional<SkinSelection> selection(UUID player) {
        return service.selectedSkin(player).getNow(java.util.Optional.empty());
    }

    /** Keeps this class free of a dependency on the GUI package. */
    private static final class MenusLike {
        private static String sourceLabel(SkinSourceType source) {
            return switch (source) {
                case MOJANG -> "mojang";
                case MINESKIN_URL -> "mineskin";
                case LIBRARY -> "library";
                case BEDROCK -> "bedrock";
                case ADMIN -> "admin";
            };
        }
    }
}
