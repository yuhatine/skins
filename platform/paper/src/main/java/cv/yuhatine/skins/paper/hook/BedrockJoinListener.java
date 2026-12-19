package cv.yuhatine.skins.paper.hook;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.net.HttpJsonClient;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.common.skin.TexturePropertyParser;
import cv.yuhatine.skins.paper.config.ConfigManager;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bedrock skin support — tier 0 (consume) and tier 1 (optional Global API lookup).
 *
 * <p>Floodgate/Geyser already convert Bedrock skins into Java-compatible signed
 * {@code textures} properties and apply them; YuhaSkins never interferes with that
 * pipeline (tier 0). Only when a Floodgate player still has no {@code textures}
 * property after the grace period and the Global API lookup is enabled, YuhaSkins
 * asks the documented GeyserMC endpoint {@code GET /v2/skin/<xuid>} for the
 * already-converted skin and applies it through the normal pipeline (tier 1). No
 * skin is ever uploaded by YuhaSkins.</p>
 */
public final class BedrockJoinListener implements Listener {

    private static final String GLOBAL_API = "https://api.geysermc.org/v2/skin/";

    private final Plugin plugin;
    private final ConfigManager config;
    private final FloodgateHook floodgate;
    private final GeyserHook geyser;
    private final SkinService service;
    private final PaperScheduler scheduler;
    private final HttpJsonClient http;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> negativeCache = new ConcurrentHashMap<>();

    public BedrockJoinListener(Plugin plugin, ConfigManager config, FloodgateHook floodgate, GeyserHook geyser,
                               SkinService service, PaperScheduler scheduler, HttpJsonClient http) {
        this.plugin = plugin;
        this.config = config;
        this.floodgate = floodgate;
        this.geyser = geyser;
        this.service = service;
        this.scheduler = scheduler;
        this.http = http;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!floodgate.isAvailable() || !floodgate.isBedrockPlayer(player)) {
            return;
        }
        if (!config.bedrockGlobalApiEnabled()) {
            return; // tier 0 only: Floodgate handles the skin
        }
        long graceTicks = config.bedrockGracePeriodSeconds() * 20L;
        scheduler.entityDelayed(player, () -> checkBedrockSkin(player), graceTicks);
    }

    private void checkBedrockSkin(Player player) {
        if (!player.isOnline()) {
            return;
        }
        PlayerProfile profile = player.getPlayerProfile();
        // Tier 0: Floodgate/Geyser already provided a textures property — consume it, do nothing.
        boolean hasTextures = profile.getProperties().stream()
                .anyMatch(property -> "textures".equals(property.getName())
                        && property.getValue() != null && !property.getValue().isBlank());
        if (hasTextures) {
            return;
        }
        String xuid = floodgate.xuid(player.getUniqueId());
        if (xuid == null || xuid.isBlank()) {
            return;
        }
        Long negativeUntil = negativeCache.get(xuid);
        if (negativeUntil != null && negativeUntil > System.currentTimeMillis()) {
            return;
        }
        if (!inFlight.add(xuid)) {
            return;
        }
        String gamertag = floodgate.bedrockUsername(player.getUniqueId());
        http.get(GLOBAL_API + xuid, Duration.ofSeconds(8),
                        HttpJsonClient.headers("User-Agent", "YuhaSkins/" + plugin.getPluginMeta().getVersion()
                                + " (Bedrock skin lookup)", "Accept", "application/json"))
                .thenApply(response -> {
                    if (!response.isOk()) {
                        return null;
                    }
                    return extractTexture(response.body());
                })
                .whenComplete((texture, error) -> {
                    inFlight.remove(xuid);
                    if (error != null || texture == null) {
                        negativeCache.put(xuid, System.currentTimeMillis() + 5 * 60_000L);
                        if (config.debug()) {
                            plugin.getLogger().info("Bedrock Global API returned no usable skin for xuid " + xuid);
                        }
                        return;
                    }
                    service.applyBedrock(player.getUniqueId(), gamertag, texture);
                });
    }

    /** Tolerant parser: accepts value/signature nested under the common shapes. */
    static SkinTexture extractTexture(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) {
                return null;
            }
            String[] values = findStrings(root.getAsJsonObject(), "value");
            String[] signatures = findStrings(root.getAsJsonObject(), "signature");
            for (int i = 0; i < values.length && i < signatures.length; i++) {
                try {
                    return TexturePropertyParser.toSkinTexture(values[i], signatures[i]);
                } catch (Exception ignored) {
                    // try next pair
                }
            }
            return null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static String[] findStrings(JsonObject object, String key) {
        java.util.List<String> found = new java.util.ArrayList<>();
        collect(object, key, found);
        return found.toArray(new String[0]);
    }

    private static void collect(JsonElement element, String key, java.util.List<String> out) {
        if (element == null) {
            return;
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (entry.getKey().equalsIgnoreCase(key) && entry.getValue().isJsonPrimitive()) {
                    out.add(entry.getValue().getAsString());
                } else {
                    collect(entry.getValue(), key, out);
                }
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collect(child, key, out);
            }
        }
    }
}
