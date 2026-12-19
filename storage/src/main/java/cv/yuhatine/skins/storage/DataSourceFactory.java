package cv.yuhatine.skins.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.util.function.Consumer;

/**
 * Creates the connection pool for the configured backend. Only the configured
 * backend's driver class is referenced, so unused drivers are never initialised.
 */
public final class DataSourceFactory {

    private DataSourceFactory() {
    }

    public static HikariDataSource create(DatabaseSettings settings, Consumer<String> logger) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("YuhaSkins-" + settings.type().id());
        config.setJdbcUrl(settings.jdbcUrl());
        config.setDriverClassName(settings.type().driverClass());
        if (settings.username() != null && !settings.username().isBlank()) {
            config.setUsername(settings.username());
        }
        if (settings.password() != null && !settings.password().isBlank()) {
            config.setPassword(settings.password());
        }
        config.setMaximumPoolSize(settings.maximumPoolSize());
        config.setMinimumIdle(settings.minimumIdle());
        config.setConnectionTimeout(settings.connectionTimeoutMs());
        config.setIdleTimeout(settings.idleTimeoutMs());
        config.setMaxLifetime(settings.maxLifetimeMs());
        config.setAutoCommit(true);
        config.setConnectionTestQuery("SELECT 1");
        if (settings.type() == DatabaseType.SQLITE) {
            // WAL keeps readers unblocked by the single writer; busy_timeout retries
            // on locked files instead of failing immediately.
            config.setConnectionInitSql("PRAGMA busy_timeout = 5000");
        }
        config.addDataSourceProperty("cachePrepStmts", "true");
        config.addDataSourceProperty("prepStmtCacheSize", "25");
        config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        try {
            HikariDataSource dataSource = new HikariDataSource(config);
            logger.accept("Storage: pool created for " + settings.type().id());
            return dataSource;
        } catch (RuntimeException ex) {
            Throwable root = ex;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            throw new StorageException("Could not connect to " + settings.type().id()
                    + " (" + ex.getClass().getSimpleName() + ": " + root.getMessage() + ")", ex);
        }
    }

    public static class StorageException extends RuntimeException {
        public StorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
