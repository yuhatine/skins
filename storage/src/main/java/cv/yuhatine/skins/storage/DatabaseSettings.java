package cv.yuhatine.skins.storage;

/**
 * Storage backend configuration. Built by the platform config loader from
 * {@code database.yml}; passwords may come from environment variables and are
 * never logged.
 */
public record DatabaseSettings(
        DatabaseType type,
        String sqliteFile,
        String host,
        int port,
        String database,
        String schema,
        String username,
        String password,
        String properties,
        int maximumPoolSize,
        int minimumIdle,
        long connectionTimeoutMs,
        long idleTimeoutMs,
        long maxLifetimeMs,
        int workerThreads,
        int queueCapacity,
        boolean autoMigrate,
        String tablePrefix) {

    public DatabaseSettings {
        if (type == null) {
            type = DatabaseType.SQLITE;
        }
        tablePrefix = sanitizePrefix(tablePrefix);
        host = host == null ? "127.0.0.1" : host;
        if (port <= 0) {
            port = type == DatabaseType.MYSQL ? 3306 : 5432;
        }
        if (maximumPoolSize <= 0) {
            maximumPoolSize = 8;
        }
        if (minimumIdle < 0 || minimumIdle > maximumPoolSize) {
            minimumIdle = Math.min(2, maximumPoolSize);
        }
        if (connectionTimeoutMs <= 0) {
            connectionTimeoutMs = 5_000L;
        }
        if (idleTimeoutMs <= 0) {
            idleTimeoutMs = 600_000L;
        }
        if (maxLifetimeMs <= 0) {
            maxLifetimeMs = 1_800_000L;
        }
        // 0 (or negative) = derive the worker count in the repository; the queue
        // capacity defaults to 256 so bursts are absorbed but memory stays bounded.
        if (workerThreads < 0) {
            workerThreads = 0;
        }
        if (queueCapacity <= 0) {
            queueCapacity = 256;
        }
    }

    public static DatabaseSettings sqliteDefault(String file) {
        return new DatabaseSettings(DatabaseType.SQLITE, file, null, 0, null, null, null, null, null,
                4, 1, 5_000L, 600_000L, 1_800_000L, 0, 256, true, "ys_");
    }

    /** Table prefix must be a safe identifier fragment (letters, digits, underscore). */
    public static String sanitizePrefix(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ys_";
        }
        String cleaned = raw.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        if (cleaned.isEmpty() || !Character.isLetter(cleaned.charAt(0)) && cleaned.charAt(0) != '_') {
            cleaned = "ys_" + cleaned;
        }
        if (cleaned.length() > 16) {
            cleaned = cleaned.substring(0, 16);
        }
        return cleaned;
    }

    public String jdbcUrl() {
        return switch (type) {
            case SQLITE -> "jdbc:sqlite:" + (sqliteFile == null || sqliteFile.isBlank() ? "data/yuhaskins.db" : sqliteFile);
            case MYSQL -> {
                String base = "jdbc:mysql://" + host + ":" + port + "/" + database;
                String props = properties == null || properties.isBlank()
                        ? "useSSL=false&characterEncoding=utf8&serverTimezone=UTC" : properties;
                yield base + "?" + props;
            }
            case POSTGRESQL -> {
                String base = "jdbc:postgresql://" + host + ":" + port + "/" + database;
                String props = properties == null ? "" : properties.trim();
                yield props.isEmpty() ? base : base + "?" + props;
            }
        };
    }

    @Override
    public String toString() {
        // Never include the password.
        return "DatabaseSettings[type=" + type + ", host=" + host + ", port=" + port
                + ", database=" + database + ", username=" + username + ", prefix=" + tablePrefix + "]";
    }
}
