package cv.yuhatine.skins.paper.config;

import cv.yuhatine.skins.common.config.YamlConfig;
import cv.yuhatine.skins.common.skin.SkinCaches;
import cv.yuhatine.skins.storage.DatabaseSettings;
import cv.yuhatine.skins.storage.DatabaseType;

import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Loads the bundled configuration files into the data folder (copying defaults on
 * first run) and exposes typed accessors. Invalid values fall back to defaults and
 * are reported once through the plugin logger.
 */
public final class ConfigManager {

    private static final List<String> FILES = List.of(
            "config.yml", "database.yml", "cache.yml", "gui.yml", "integrations.yml", "permissions.yml");

    private final YamlConfig config;
    private final YamlConfig database;
    private final YamlConfig cache;
    private final YamlConfig gui;
    private final YamlConfig integrations;
    private final YamlConfig permissions;
    private final Path dataFolder;

    private ConfigManager(YamlConfig config, YamlConfig database, YamlConfig cache, YamlConfig gui,
                          YamlConfig integrations, YamlConfig permissions, Path dataFolder) {
        this.config = config;
        this.database = database;
        this.cache = cache;
        this.gui = gui;
        this.integrations = integrations;
        this.permissions = permissions;
        this.dataFolder = dataFolder;
    }

    public static ConfigManager load(Plugin plugin, Path dataFolder) {
        for (String file : FILES) {
            copyDefaultIfMissing(plugin, dataFolder, file);
        }
        return new ConfigManager(
                YamlConfig.load(dataFolder.resolve("config.yml")),
                YamlConfig.load(dataFolder.resolve("database.yml")),
                YamlConfig.load(dataFolder.resolve("cache.yml")),
                YamlConfig.load(dataFolder.resolve("gui.yml")),
                YamlConfig.load(dataFolder.resolve("integrations.yml")),
                YamlConfig.load(dataFolder.resolve("permissions.yml")),
                dataFolder);
    }

    private static void copyDefaultIfMissing(Plugin plugin, Path dataFolder, String fileName) {
        Path target = dataFolder.resolve(fileName);
        if (Files.exists(target)) {
            return;
        }
        try (InputStream resource = plugin.getResource(fileName)) {
            if (resource == null) {
                return;
            }
            Files.createDirectories(target.getParent());
            Files.copy(resource, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            plugin.getLogger().warning("Could not write default " + fileName + ": " + error.getMessage());
        }
    }

    public YamlConfig config() {
        return config;
    }

    public YamlConfig database() {
        return database;
    }

    public YamlConfig cache() {
        return cache;
    }

    public YamlConfig gui() {
        return gui;
    }

    public YamlConfig integrations() {
        return integrations;
    }

    public YamlConfig permissions() {
        return permissions;
    }

    // ------------------------------------------------------------- typed views

    public boolean debug() {
        return config.getBoolean("general.debug", false);
    }

    public String refreshMode() {
        return config.getString("general.skin-refresh.mode", "auto").toLowerCase(java.util.Locale.ROOT);
    }

    public int refreshVerifyTicks() {
        return Math.max(1, config.getInt("general.skin-refresh.verify-after-ticks", 10));
    }

    public int requestCooldownSeconds() {
        return Math.max(0, config.getInt("general.request-cooldown-seconds", 0));
    }

    public String dialogPreference() {
        return config.getString("general.input.dialog", "auto").toLowerCase(java.util.Locale.ROOT);
    }

    public int libraryPageSize() {
        int size = config.getInt("general.library.page-size", 28);
        return Math.max(1, Math.min(size, 45));
    }

    public int libraryMaxEntries() {
        return Math.max(1, config.getInt("general.library.max-entries-per-player", 100));
    }

    public boolean anvilFallbackEnabled() {
        return config.getBoolean("general.input.anvil-fallback", true);
    }

    public boolean placeholderApiEnabled() {
        return integrations.getBoolean("placeholderapi.enabled", true);
    }

    public boolean floodgateEnabled() {
        return integrations.getBoolean("floodgate.enabled", true);
    }

    public boolean geyserEnabled() {
        return integrations.getBoolean("geyser.enabled", true);
    }

    public boolean packetEventsEnabled() {
        return integrations.getBoolean("packetevents.enabled", true);
    }

    public boolean bedrockGlobalApiEnabled() {
        return integrations.getBoolean("bedrock.global-api.enabled", true);
    }

    public int bedrockGracePeriodSeconds() {
        return Math.max(1, integrations.getInt("bedrock.grace-period-seconds", 10));
    }

    public String language() {
        return config.getString("general.language", "en_US");
    }

    public DatabaseSettings databaseSettings() {
        DatabaseType type = DatabaseType.parse(database.getString("database.type", "sqlite"), DatabaseType.SQLITE);
        String prefix = database.getString("database.table-prefix", "ys_");
        return new DatabaseSettings(
                type,
                sqliteFile(database.getString("database.sqlite.file", "data/yuhaskins.db")),
                database.getString("database.mysql.host", "127.0.0.1"),
                database.getInt("database.mysql.port", 3306),
                database.getString("database.mysql.database", "yuhaskins"),
                database.getString("database.postgresql.schema", "public"),
                database.getString(type == DatabaseType.POSTGRESQL ? "database.postgresql.username"
                        : "database.mysql.username", "yuhaskins"),
                database.getString(type == DatabaseType.POSTGRESQL ? "database.postgresql.password"
                        : "database.mysql.password", ""),
                database.getString(type == DatabaseType.POSTGRESQL ? "database.postgresql.properties" : "database.mysql.properties", null),
                database.getInt("database.pool.maximum-pool-size", 8),
                database.getInt("database.pool.minimum-idle", 2),
                database.getLong("database.pool.connection-timeout-ms", 5_000L),
                database.getLong("database.pool.idle-timeout-ms", 600_000L),
                database.getLong("database.pool.max-lifetime-ms", 1_800_000L),
                database.getInt("database.executor.worker-threads", 0),
                database.getInt("database.executor.queue-capacity", 256),
                database.getBoolean("database.migration.auto", true),
                prefix);
    }

    /** Resolves the SQLite file inside the data folder and creates its directories. */
    private String sqliteFile(String raw) {
        String value = raw == null || raw.isBlank() ? "data/yuhaskins.db" : raw.trim();
        Path path = Path.of(value);
        if (!path.isAbsolute()) {
            path = dataFolder.resolve(value);
        }
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException | RuntimeException ignored) {
            // The pool initialisation reports the concrete failure with its path.
        }
        return path.toString();
    }

    public SkinCaches.Settings cacheSettings() {
        long hours = 1000L * 60 * 60;
        return new SkinCaches.Settings(
                cache.getLong("profile.ttl-minutes", 360) * 60_000L,
                cache.getLong("negative-ttl-minutes", 2) * 60_000L,
                Math.max(1, cache.getInt("profile.max-size", 10_000)),
                cache.getLong("url.ttl-minutes", 1440) * 60_000L,
                Math.max(1, cache.getInt("url.max-size", 2_000)),
                cache.getLong("selection.ttl-minutes", 30) * 60_000L,
                Math.max(1, cache.getInt("selection.max-size", 5_000)));
    }

    public String mineSkinApiKey() {
        return config.getString("mineskin.api-key", "");
    }

    public String mineSkinBaseUrl() {
        String value = config.getString("mineskin.base-url", "https://api.mineskin.org");
        return value == null || value.isBlank() ? "https://api.mineskin.org" : value;
    }

    public int mineSkinRequestTimeoutSeconds() {
        return Math.max(5, config.getInt("mineskin.request-timeout-seconds", 120));
    }

    public int mojangTimeoutSeconds() {
        return Math.max(1, config.getInt("mineskin.mojang-timeout-seconds", 8));
    }

    public List<String> allowedTextureHosts() {
        return integrations.getStringList("bedrock.allowed-texture-hosts");
    }
}
