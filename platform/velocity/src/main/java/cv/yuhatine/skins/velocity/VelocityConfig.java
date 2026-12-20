package cv.yuhatine.skins.velocity;

import cv.yuhatine.skins.common.config.YamlConfig;
import cv.yuhatine.skins.storage.DatabaseSettings;
import cv.yuhatine.skins.storage.DatabaseType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Loads {@code plugins/YuhaSkinsVelocity/config.yml} (bundled defaults on first run). */
public final class VelocityConfig {

    private final YamlConfig config;
    private final Path dataDirectory;

    private VelocityConfig(YamlConfig config, Path dataDirectory) {
        this.config = config;
        this.dataDirectory = dataDirectory;
    }

    public static VelocityConfig load(Path dataDirectory) {
        Path file = dataDirectory.resolve("config.yml");
        try {
            Files.createDirectories(dataDirectory);
            if (!Files.exists(file)) {
                try (InputStream defaults = VelocityConfig.class.getResourceAsStream("/config.yml")) {
                    if (defaults != null) {
                        Files.copy(defaults, file, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
        } catch (IOException ignored) {
            // defaults below apply when the file cannot be written
        }
        return new VelocityConfig(YamlConfig.load(file), dataDirectory);
    }

    public boolean applyOnLogin() {
        return config.getBoolean("apply-on-login.enabled", true);
    }

    public int loginTimeoutMillis() {
        return Math.max(200, config.getInt("apply-on-login.timeout-millis", 1500));
    }

    public boolean syncRelayEnabled() {
        return config.getBoolean("sync.enabled", true);
    }

    private String sqliteFile(String raw) {
        String value = raw == null || raw.isBlank() ? "data/yuhaskins.db" : raw.trim();
        Path path = Path.of(value);
        if (!path.isAbsolute()) {
            path = dataDirectory.resolve(value);
        }
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException | RuntimeException ignored) {
            // pool initialisation reports the concrete failure
        }
        return path.toString();
    }

    public DatabaseSettings databaseSettings() {
        DatabaseType type = DatabaseType.parse(config.getString("database.type", "mysql"), DatabaseType.MYSQL);
        boolean postgres = type == DatabaseType.POSTGRESQL;
        return new DatabaseSettings(
                type,
                sqliteFile(config.getString("database.sqlite.file", "data/yuhaskins.db")),
                config.getString(postgres ? "database.postgresql.host" : "database.mysql.host", "127.0.0.1"),
                config.getInt(postgres ? "database.postgresql.port" : "database.mysql.port",
                        postgres ? 5432 : 3306),
                config.getString(postgres ? "database.postgresql.database" : "database.mysql.database", "yuhaskins"),
                config.getString("database.postgresql.schema", "public"),
                config.getString(postgres ? "database.postgresql.username" : "database.mysql.username", "yuhaskins"),
                config.getString(postgres ? "database.postgresql.password" : "database.mysql.password", ""),
                config.getString(postgres ? "database.postgresql.properties" : "database.mysql.properties", null),
                config.getInt("database.pool.maximum-pool-size", 4),
                config.getInt("database.pool.minimum-idle", 1),
                config.getLong("database.pool.connection-timeout-ms", 3_000L),
                config.getLong("database.pool.idle-timeout-ms", 600_000L),
                config.getLong("database.pool.max-lifetime-ms", 1_800_000L),
                config.getInt("database.executor.worker-threads", 0),
                config.getInt("database.executor.queue-capacity", 256),
                config.getBoolean("database.migration.auto", true),
                config.getString("database.table-prefix", "ys_"));
    }
}
