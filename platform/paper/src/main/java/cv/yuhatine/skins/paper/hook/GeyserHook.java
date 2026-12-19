package cv.yuhatine.skins.paper.hook;

import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** Geyser detection (soft dependency). Used only for identity metadata. */
public final class GeyserHook {

    private final Plugin plugin;
    private final boolean available;

    public GeyserHook(Plugin plugin) {
        this.plugin = plugin;
        boolean present = plugin.getServer().getPluginManager().getPlugin("Geyser") != null;
        boolean apiPresent;
        try {
            Class.forName("org.geysermc.geyser.api.GeyserApi");
            apiPresent = true;
        } catch (Throwable missing) {
            apiPresent = false;
        }
        this.available = present && apiPresent;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isBedrockPlayer(UUID player) {
        if (!available) {
            return false;
        }
        try {
            return org.geysermc.geyser.api.GeyserApi.api() != null
                    && org.geysermc.geyser.api.GeyserApi.api().isBedrockPlayer(player);
        } catch (Throwable error) {
            return false;
        }
    }
}
