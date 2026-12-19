package cv.yuhatine.skins.paper.hook;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Floodgate detection (soft dependency).
 *
 * <p>Floodgate already converts Bedrock skins to Java-compatible signed texture
 * properties and applies them itself; YuhaSkins only observes them. See
 * {@code plans/bedrock-integration.md}.</p>
 */
public final class FloodgateHook {

    private final Plugin plugin;
    private final boolean available;

    public FloodgateHook(Plugin plugin) {
        this.plugin = plugin;
        boolean present = plugin.getServer().getPluginManager().getPlugin("Floodgate") != null;
        boolean apiPresent;
        try {
            Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            apiPresent = true;
        } catch (Throwable missing) {
            apiPresent = false;
        }
        this.available = present && apiPresent;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isBedrockPlayer(Player player) {
        return available && isBedrockPlayer(player.getUniqueId());
    }

    public boolean isBedrockPlayer(UUID player) {
        if (!available) {
            return false;
        }
        try {
            return org.geysermc.floodgate.api.FloodgateApi.getInstance().isFloodgatePlayer(player);
        } catch (Throwable error) {
            return false;
        }
    }

    /** Xbox XUID of a Floodgate player, or null when unavailable. */
    public String xuid(UUID player) {
        if (!available) {
            return null;
        }
        try {
            org.geysermc.floodgate.api.player.FloodgatePlayer floodgatePlayer =
                    org.geysermc.floodgate.api.FloodgateApi.getInstance().getPlayer(player);
            return floodgatePlayer == null ? null : floodgatePlayer.getXuid();
        } catch (Throwable error) {
            return null;
        }
    }

    public String bedrockUsername(UUID player) {
        if (!available) {
            return null;
        }
        try {
            org.geysermc.floodgate.api.player.FloodgatePlayer floodgatePlayer =
                    org.geysermc.floodgate.api.FloodgateApi.getInstance().getPlayer(player);
            return floodgatePlayer == null ? null : floodgatePlayer.getUsername();
        } catch (Throwable error) {
            return null;
        }
    }
}
