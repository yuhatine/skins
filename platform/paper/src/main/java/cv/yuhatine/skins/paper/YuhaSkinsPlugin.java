package cv.yuhatine.skins.paper;

import cv.yuhatine.skins.api.SkinChangeEvent;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.api.YuhaSkinsApi;
import cv.yuhatine.skins.common.net.HttpJsonClient;
import cv.yuhatine.skins.common.net.MineSkinClient;
import cv.yuhatine.skins.common.net.MojangClient;
import cv.yuhatine.skins.common.net.RateLimiter;
import cv.yuhatine.skins.common.skin.SkinCaches;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.common.validate.SkinUrlValidator;
import cv.yuhatine.skins.paper.api.YuhaSkinsApiImpl;
import cv.yuhatine.skins.paper.command.SkinCommand;
import cv.yuhatine.skins.paper.config.ConfigManager;
import cv.yuhatine.skins.paper.gui.GuiListener;
import cv.yuhatine.skins.paper.gui.Menus;
import cv.yuhatine.skins.paper.hook.BedrockJoinListener;
import cv.yuhatine.skins.paper.hook.FloodgateHook;
import cv.yuhatine.skins.paper.hook.GeyserHook;
import cv.yuhatine.skins.paper.hook.PlaceholderHook;
import cv.yuhatine.skins.paper.i18n.Messages;
import cv.yuhatine.skins.paper.input.InputService;
import cv.yuhatine.skins.paper.listener.PlayerListener;
import cv.yuhatine.skins.paper.packet.PacketEventsBridge;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import cv.yuhatine.skins.paper.skin.PaperSkinApplier;
import cv.yuhatine.skins.paper.sync.SyncChannel;
import cv.yuhatine.skins.storage.JdbcSkinRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * YuhaSkins — Paper/Folia plugin entry point.
 *
 * <p>Startup order matters: configuration and messages first, then storage (async),
 * then the skin service and platform adapters, then GUI/input/listeners/commands,
 * then hooks and the public API. Every step is guarded so a single failure disables
 * only the affected feature with a clear log line instead of crashing the server.</p>
 */
public final class YuhaSkinsPlugin extends JavaPlugin {

    private ConfigManager configManager;
    private Messages messages;
    private PaperScheduler scheduler;
    private HttpJsonClient http;
    private SkinCaches caches;
    private SkinUrlValidator urlValidator;
    private MojangClient mojangClient;
    private MineSkinClient mineSkinClient;
    private JdbcSkinRepository repository;
    private SkinService skinService;
    private PacketEventsBridge packets;
    private PaperSkinApplier applier;
    private InputService input;
    private Menus menus;
    private SyncChannel syncChannel;
    private FloodgateHook floodgateHook;
    private GeyserHook geyserHook;
    private YuhaSkinsApiImpl api;
    private SkinCommand command;
    private PlaceholderHook placeholderHook;

    private final Map<UUID, Long> libraryCounts = new ConcurrentHashMap<>();

    @Override
    public void onLoad() {
        getLogger().info("YuhaSkins loading (version " + getDescription().getVersion() + ")");
    }

    @Override
    public void onEnable() {
        try {
            bootstrap();
        } catch (Throwable error) {
            getLogger().log(java.util.logging.Level.SEVERE, "YuhaSkins failed to enable", error);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private void bootstrap() {
        scheduler = new PaperScheduler(this);
        configManager = ConfigManager.load(this, getDataFolder().toPath());
        messages = Messages.load(this, getDataFolder().toPath(), configManager.language());
        http = new HttpJsonClient(Duration.ofSeconds(5));
        caches = new SkinCaches(configManager.cacheSettings());
        urlValidator = new SkinUrlValidator();

        String userAgent = "YuhaSkins/" + getDescription().getVersion() + " (Paper";
        mojangClient = new MojangClient(http, userAgent + ")");
        mineSkinClient = new MineSkinClient(http, configManager.mineSkinBaseUrl(),
                configManager.mineSkinApiKey(), userAgent + ")", new RateLimiter(500L),
                Duration.ofSeconds(configManager.mineSkinRequestTimeoutSeconds()),
                Duration.ofSeconds(2), Duration.ofSeconds(configManager.mineSkinRequestTimeoutSeconds()));

        repository = new JdbcSkinRepository(configManager.databaseSettings(),
                message -> getLogger().info(message));
        repository.init().whenComplete((ignored, error) -> scheduler.global(() -> {
            if (error != null) {
                getLogger().severe("Storage is unavailable: " + error.getMessage());
            } else if (repository.isAvailable()) {
                getLogger().info("Storage ready (" + configManager.databaseSettings().type().id() + ")");
            } else {
                getLogger().severe("Storage is unavailable (see previous log line); "
                        + "YuhaSkins keeps running with degraded features");
            }
        }));

        packets = new PacketEventsBridge(this, scheduler);
        if (configManager.packetEventsEnabled()) {
            packets.init();
        }
        applier = new PaperSkinApplier(configManager, packets, scheduler);

        skinService = new SkinService(repository, mojangClient, mineSkinClient, caches, urlValidator,
                Runnable::run, applier, this::onSkinChanged,
                Set.copyOf(configManager.allowedTextureHosts()));

        input = new InputService(this, configManager, messages, skinService, scheduler);
        menus = new Menus(this, configManager, messages, skinService, scheduler, input);
        input.registerListeners();

        syncChannel = new SyncChannel(this, skinService, scheduler);
        syncChannel.register();

        getServer().getPluginManager().registerEvents(new GuiListener(menus), this);
        getServer().getPluginManager().registerEvents(new PlayerListener(this, skinService, syncChannel), this);

        floodgateHook = new FloodgateHook(this);
        geyserHook = new GeyserHook(this);
        if (floodgateHook.isAvailable() && configManager.bedrockGlobalApiEnabled()) {
            getServer().getPluginManager().registerEvents(
                    new BedrockJoinListener(this, configManager, floodgateHook, geyserHook, skinService,
                            scheduler, http), this);
        }

        registerCommands();
        registerHooks();

        api = new YuhaSkinsApiImpl(skinService, getDescription().getVersion());
        getServer().getServicesManager().register(YuhaSkinsApi.class, api, this, ServicePriority.Normal);

        getLogger().info("YuhaSkins enabled (folia=" + scheduler.isFolia()
                + ", dialogs=" + input.isDialogAvailable()
                + ", packetevents=" + packets.isAvailable()
                + ", floodgate=" + floodgateHook.isAvailable()
                + ", geyser=" + geyserHook.isAvailable() + ")");
    }

    private void registerCommands() {
        command = new SkinCommand(this, messages, skinService, menus, scheduler);
        for (String name : new String[]{"yuhaskin", "skin"}) {
            var commandHandle = getCommand(name);
            if (commandHandle != null) {
                commandHandle.setExecutor(command);
                commandHandle.setTabCompleter(command);
            }
        }
    }

    private void registerHooks() {
        if (!configManager.placeholderApiEnabled()
                || getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }
        // Probe with Class.forName BEFORE referencing PlaceholderHook: loading a class
        // whose superclass is missing would throw NoClassDefFoundError at the call site.
        try {
            Class.forName("me.clip.placeholderapi.expansion.PlaceholderExpansion");
        } catch (Throwable missing) {
            getLogger().warning("PlaceholderAPI is installed but its API classes are unavailable");
            return;
        }
        try {
            placeholderHook = new PlaceholderHook(skinService, this::libraryCount);
            if (placeholderHook.register()) {
                getLogger().info("PlaceholderAPI expansion registered (%yuhaskins_%)");
            } else {
                getLogger().warning("PlaceholderAPI expansion could not be registered");
            }
        } catch (Throwable error) {
            placeholderHook = null;
            getLogger().warning("PlaceholderAPI hook failed: " + error);
        }
    }

    @Override
    public void onDisable() {
        if (placeholderHook != null) {
            try {
                placeholderHook.unregister();
            } catch (Throwable ignored) {
                // PlaceholderAPI already gone
            }
        }
        if (syncChannel != null) {
            syncChannel.unregister();
        }
        if (packets != null) {
            packets.shutdown();
        }
        if (urlValidator != null) {
            urlValidator.close(); // releases the bounded DNS executor
        }
        if (repository != null) {
            repository.close();
        }
        if (api != null) {
            getServer().getServicesManager().unregister(YuhaSkinsApi.class, api);
        }
        getLogger().info("YuhaSkins disabled");
    }

    // ------------------------------------------------------------------ api

    /** Reloads configuration and messages; keeps storage and caches. */
    public void reloadPlugin() {
        configManager = ConfigManager.load(this, getDataFolder().toPath());
        messages = Messages.load(this, getDataFolder().toPath(), configManager.language());
        caches = new SkinCaches(configManager.cacheSettings());
        getLogger().info("YuhaSkins configuration reloaded");
    }

    public ConfigManager configManager() {
        return configManager;
    }

    public Messages messages() {
        return messages;
    }

    public JdbcSkinRepository repository() {
        return repository;
    }

    public SkinService skinService() {
        return skinService;
    }

    public long libraryCount(UUID player) {
        return libraryCounts.getOrDefault(player, 0L);
    }

    public void refreshLibraryCount(UUID player) {
        repository.countLibrary(player).thenAccept(count -> libraryCounts.put(player, count));
    }

    private void onSkinChanged(SkinChangeEvent event) {
        refreshLibraryCount(event.player());
        Player player = Bukkit.getPlayer(event.player());
        if (player != null && player.isOnline()) {
            syncChannel.publish(player, event.revision());
        }
    }

    /** Applies a resolved texture to an online player (used by integrations). */
    public void applyTexture(Player player, SkinTexture texture) {
        applier.apply(player.getUniqueId(), texture, 0L, cv.yuhatine.skins.api.SkinChangeCause.ADMIN);
    }
}
