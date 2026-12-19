package cv.yuhatine.skins.paper.input;

import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.common.text.TextRenderer;
import cv.yuhatine.skins.paper.config.ConfigManager;
import cv.yuhatine.skins.paper.i18n.Failures;
import cv.yuhatine.skins.paper.i18n.Messages;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Input abstraction: Dialog API when available, Anvil GUI fallback otherwise.
 * Both paths feed the same validation + async processing pipeline.
 */
public final class InputService {

    public enum InputType { URL, USERNAME }

    private final Plugin plugin;
    private final ConfigManager config;
    private final Messages messages;
    private final SkinService service;
    private final PaperScheduler scheduler;
    private final boolean dialogAvailable;
    private final AnvilInputProvider anvilProvider;

    private final Map<UUID, Consumer<String>> dialogCallbacks = new ConcurrentHashMap<>();
    private final Map<UUID, Consumer<String>> anvilCallbacks = new ConcurrentHashMap<>();

    public InputService(Plugin plugin, ConfigManager config, Messages messages, SkinService service,
                        PaperScheduler scheduler) {
        this.plugin = plugin;
        this.config = config;
        this.messages = messages;
        this.service = service;
        this.scheduler = scheduler;
        this.dialogAvailable = DialogSupport.isAvailable();
        this.anvilProvider = new AnvilInputProvider(this);
    }

    public void registerListeners() {
        if (dialogAvailable) {
            plugin.getServer().getPluginManager().registerEvents(new DialogInputListener(this), plugin);
        }
        plugin.getServer().getPluginManager().registerEvents(anvilProvider, plugin);
    }

    public Plugin plugin() {
        return plugin;
    }

    public boolean isDialogAvailable() {
        return dialogAvailable;
    }

    /** Requests text input from the player; the callback receives the raw trimmed text. */
    public void request(Player player, InputType type, Consumer<String> callback) {
        String preference = config.dialogPreference();
        boolean useDialog = dialogAvailable && !"anvil".equals(preference);
        String key = type.name().toLowerCase(Locale.ROOT);

        if (useDialog) {
            dialogCallbacks.put(player.getUniqueId(), callback);
            try {
                DialogInputProvider.show(player,
                        messages.config(messages.raw("input." + key + ".title", Map.of())),
                        messages.config(messages.raw("input." + key + ".label", Map.of())),
                        messages.config(messages.raw("input.confirm", Map.of())),
                        messages.config(messages.raw("input.cancel", Map.of())),
                        type == InputType.URL ? 256 : 16);
                return;
            } catch (Throwable error) {
                dialogCallbacks.remove(player.getUniqueId());
                plugin.getLogger().warning("Dialog input failed, falling back to anvil: " + error.getMessage());
            }
        }
        if (!config.anvilFallbackEnabled()) {
            messages.send(player, "errors.input-unavailable");
            return;
        }
        anvilCallbacks.put(player.getUniqueId(), callback);
        anvilProvider.open(player, messages.config(messages.raw("input." + key + ".title", Map.of())));
    }

    public void requestUrl(Player player, Consumer<String> callback) {
        request(player, InputType.URL, callback);
    }

    public void requestUsername(Player player, Consumer<String> callback) {
        request(player, InputType.USERNAME, callback);
    }

    Consumer<String> takeDialogCallback(UUID player) {
        return dialogCallbacks.remove(player);
    }

    Consumer<String> takeAnvilCallback(UUID player) {
        return anvilCallbacks.remove(player);
    }

    void discardAnvilCallback(UUID player) {
        anvilCallbacks.remove(player);
    }

    /** Drops pending dialog/anvil callbacks when a player disconnects. */
    public void forgetPlayer(UUID player) {
        dialogCallbacks.remove(player);
        anvilCallbacks.remove(player);
    }

    /** Validates and processes an input entry; called by both input providers. */
    public void submit(Player player, InputType type, String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            messages.send(player, "errors.empty-input");
            return;
        }
        CompletableFuture<SkinApplyResult> future = type == InputType.URL
                ? service.applyUrl(player.getUniqueId(), text)
                : service.applyUsername(player.getUniqueId(), text);

        future.whenComplete((result, error) -> scheduler.entity(player, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (error != null) {
                Failures.send(messages, player, error);
                return;
            }
            messages.send(player, "skin-applied", Messages.args(
                    "source", type == InputType.URL ? "URL" : text));
        }));
    }

    /** Renders a raw config string (used by providers for titles/labels). */
    public Component render(String raw) {
        return TextRenderer.render(raw);
    }
}
