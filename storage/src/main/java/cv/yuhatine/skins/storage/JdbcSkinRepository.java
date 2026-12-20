package cv.yuhatine.skins.storage;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinModel;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.storage.SkinRepository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * JDBC implementation of {@link SkinRepository} backed by HikariCP.
 *
 * <p>All SQL runs on a small dedicated pool (never the server thread, never the
 * common pool). Migrations run once at {@link #init()} inside a transaction where
 * the backend allows it; failures mark storage unavailable and are reported
 * through the provided logger.</p>
 */
public final class JdbcSkinRepository implements SkinRepository {

    private static final int SCHEMA_VERSION = 1;
    private static final long INIT_TIMEOUT_SECONDS = 10;
    private static final long SHUTDOWN_DRAIN_SECONDS = 3;

    private final DatabaseSettings settings;
    private final SqlDialect dialect;
    private final Consumer<String> logger;
    private final ExecutorService executor;

    private volatile HikariDataSource dataSource;
    private volatile boolean available;
    private volatile int schemaVersion = -1;

    public JdbcSkinRepository(DatabaseSettings settings, Consumer<String> logger) {
        this(settings, logger, null);
    }

    /** Test constructor with an injected executor (still drained by {@link #close()}). */
    JdbcSkinRepository(DatabaseSettings settings, Consumer<String> logger, ExecutorService injectedExecutor) {
        this.settings = settings;
        this.dialect = SqlDialect.of(settings.type(), settings.tablePrefix());
        this.logger = logger == null ? message -> { } : logger;
        int workers = settings.workerThreads() > 0
                ? settings.workerThreads()
                : Math.max(2, settings.maximumPoolSize() / 2);
        // Bounded queue + abort policy: saturation and shutdown *reject* work, and the
        // rejection is surfaced to the caller as an exceptionally-completed future.
        // A caller-runs fallback is explicitly forbidden (it would execute JDBC on the
        // calling server thread).
        if (injectedExecutor != null) {
            this.executor = injectedExecutor;
        } else {
            this.executor = new ThreadPoolExecutor(
                    workers, workers, 60L, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(Math.max(1, settings.queueCapacity())),
                    task -> {
                        Thread thread = new Thread(task, "YuhaSkins-Storage");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());
        }
    }

    @Override
    public CompletableFuture<Void> init() {
        return CompletableFuture.runAsync(() -> {
            try {
                this.dataSource = DataSourceFactory.create(settings, logger);
                if (settings.autoMigrate()) {
                    migrate();
                }
                this.available = true;
            } catch (Throwable error) {
                this.available = false;
                String message = "Storage initialisation failed for " + settings.type().id()
                        + ": " + error.getMessage();
                logger.accept(message);
            }
        }, executor);
    }

    private void migrate() throws SQLException {
        this.schemaVersion = new MigrationRunner(settings, dialect, logger).run(dataSource.getConnection());
    }

    // ---------------------------------------------------------------- selects

    @Override
    public CompletableFuture<Optional<SkinSelection>> findSelection(UUID player) {
        return query("findSelection", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(dialect.selectSelection())) {
                statement.setString(1, player.toString());
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new SkinSelection(
                            player,
                            readTexture(result),
                            SkinSourceType.valueOf(result.getString("source_type")),
                            result.getString("source_value"),
                            result.getLong("revision")));
                }
            }
        });
    }

    @Override
    public CompletableFuture<SkinSelection> select(UUID player, String username, SkinSourceType source,
                                                   String sourceValue, SkinTexture texture) {
        return transaction("select", connection -> {
            long textureId = upsertTexture(connection, texture);
            long skinId = upsertSkin(connection, textureId, source, sourceValue, username, texture);
            long now = System.currentTimeMillis();

            if (updatePlayer(connection, player, username, skinId, now) == 0) {
                // Player row does not exist yet: insert it. A concurrent insert from
                // another server is handled by re-running the update below.
                try (PreparedStatement insert = connection.prepareStatement(dialect.insertPlayerSelection())) {
                    insert.setString(1, player.toString());
                    insert.setString(2, username);
                    insert.setLong(3, skinId);
                    insert.setLong(4, now);
                    insert.executeUpdate();
                } catch (SQLException duplicate) {
                    updatePlayer(connection, player, username, skinId, now);
                }
            }
            long revision = playerRevision(connection, player);
            return new SkinSelection(player, texture, source, sourceValue, revision);
        });
    }

    @Override
    public CompletableFuture<Void> clearSelection(UUID player) {
        return transaction("clearSelection", connection -> {
            long now = System.currentTimeMillis();
            int updated;
            try (PreparedStatement update = connection.prepareStatement(dialect.updatePlayerClear())) {
                update.setLong(1, now);
                update.setString(2, player.toString());
                updated = update.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement insert = connection.prepareStatement(dialect.insertPlayerClear())) {
                    insert.setString(1, player.toString());
                    insert.setLong(2, now);
                    insert.executeUpdate();
                } catch (SQLException duplicate) {
                    try (PreparedStatement update = connection.prepareStatement(dialect.updatePlayerClear())) {
                        update.setLong(1, now);
                        update.setString(2, player.toString());
                        update.executeUpdate();
                    }
                }
            }
            return null;
        });
    }

    // ---------------------------------------------------------------- library

    @Override
    public CompletableFuture<SkinLibraryEntry> saveLibraryEntry(UUID player, String name, SkinTexture texture,
                                                                SkinSourceType source, String sourceValue) {
        return transaction("saveLibraryEntry", connection -> {
            long textureId = upsertTexture(connection, texture);
            long skinId = upsertSkin(connection, textureId, source, sourceValue, name, texture);
            long now = System.currentTimeMillis();
            try (PreparedStatement insert = connection.prepareStatement(dialect.insertLibraryEntry(),
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.setString(1, player.toString());
                insert.setLong(2, skinId);
                insert.setString(3, name);
                insert.setLong(4, now);
                insert.executeUpdate();
                long id = generatedKey(insert, connection, player, name);
                return new SkinLibraryEntry(id, name, texture, source, sourceValue, false,
                        Instant.ofEpochMilli(now));
            } catch (SQLException error) {
                if (isDuplicate(error)) {
                    throw new SkinApiException(SkinApiException.Reason.LIBRARY_ENTRY_EXISTS,
                            "You already have a library entry named '" + name + "'");
                }
                throw error;
            }
        });
    }

    @Override
    public CompletableFuture<Optional<SkinLibraryEntry>> findLibraryEntry(UUID player, String name) {
        return query("findLibraryEntry", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(dialect.selectLibraryEntryByName())) {
                statement.setString(1, player.toString());
                statement.setString(2, name);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(readLibraryEntry(result)) : Optional.empty();
                }
            }
        });
    }

    @Override
    public CompletableFuture<SkinLibraryPage> libraryPage(UUID player, int page, int pageSize) {
        return query("libraryPage", connection -> {
            int size = Math.max(1, Math.min(pageSize, 45));
            int requestedPage = Math.max(0, page);
            long total;
            try (PreparedStatement count = connection.prepareStatement(dialect.countLibrary())) {
                count.setString(1, player.toString());
                try (ResultSet result = count.executeQuery()) {
                    total = result.next() ? result.getLong(1) : 0L;
                }
            }
            int totalPages = (int) Math.max(1L, (total + size - 1) / size);
            int safePage = Math.min(requestedPage, totalPages - 1);

            List<SkinLibraryEntry> entries = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(dialect.selectLibraryPage())) {
                statement.setString(1, player.toString());
                statement.setInt(2, size);
                statement.setInt(3, safePage * size);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        entries.add(readLibraryEntry(result));
                    }
                }
            }
            return new SkinLibraryPage(entries, safePage, size, total, totalPages);
        });
    }

    @Override
    public CompletableFuture<Void> deleteLibraryEntry(UUID player, String name) {
        return transaction("deleteLibraryEntry", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(dialect.deleteLibraryEntry())) {
                statement.setString(1, player.toString());
                statement.setString(2, name);
                int deleted = statement.executeUpdate();
                if (deleted == 0) {
                    throw new SkinApiException(SkinApiException.Reason.LIBRARY_ENTRY_NOT_FOUND,
                            "No library entry named '" + name + "'");
                }
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<List<SkinLibraryEntry>> searchLibrary(UUID player, String query, int limit) {
        return query("searchLibrary", connection -> {
            String like = "%" + (query == null ? "" : query.trim()) + "%";
            String sql = "SELECT l.id, l.display_name, l.visibility, l.created_at, s.source_type, s.source_value, "
                    + "t.texture_value, t.texture_signature, t.texture_hash, t.model, t.texture_url "
                    + "FROM " + dialect.table("library") + " l "
                    + "JOIN " + dialect.table("skins") + " s ON l.skin_id = s.id "
                    + "JOIN " + dialect.table("skin_textures") + " t ON s.texture_id = t.id "
                    + "WHERE l.player_uuid = ? AND LOWER(l.display_name) LIKE LOWER(?) "
                    + "ORDER BY l.created_at DESC, l.id DESC LIMIT ?";
            List<SkinLibraryEntry> entries = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, player.toString());
                statement.setString(2, like);
                statement.setInt(3, Math.max(1, Math.min(limit, 45)));
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        entries.add(readLibraryEntry(result));
                    }
                }
            }
            return entries;
        });
    }

    @Override
    public CompletableFuture<Long> countLibrary(UUID player) {
        return query("countLibrary", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(dialect.countLibrary())) {
                statement.setString(1, player.toString());
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? result.getLong(1) : 0L;
                }
            }
        });
    }

    @Override
    public CompletableFuture<StorageStatus> status() {
        long start = System.currentTimeMillis();
        return query("status", connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery(dialect.ping())) {
                result.next();
            }
            HikariPoolMXBean pool = dataSource == null ? null : dataSource.getHikariPoolMXBean();
            return new StorageStatus(available, settings.type().id(),
                    pool == null ? 0 : pool.getActiveConnections(),
                    pool == null ? 0 : pool.getIdleConnections(),
                    pool == null ? 0 : pool.getTotalConnections(),
                    schemaVersion, System.currentTimeMillis() - start, "ok");
        }).exceptionally(error -> StorageStatus.unavailable(settings.type().id(),
                error.getMessage() == null ? "unavailable" : error.getMessage()));
    }

    @Override
    public void close() {
        available = false;
        executor.shutdown();
        boolean drained;
        try {
            drained = executor.awaitTermination(SHUTDOWN_DRAIN_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            drained = false;
        }
        if (!drained) {
            // Tasks that never started are rejected (their futures complete
            // exceptionally below); tasks already running a transaction are allowed
            // to finish and are never cancelled mid-statement.
            for (Runnable queued : executor.shutdownNow()) {
                if (queued instanceof SqlTask task) {
                    task.future.completeExceptionally(busy());
                }
            }
        }
        if (dataSource != null) {
            try {
                dataSource.close();
            } catch (RuntimeException ignored) {
                // already closed
            }
        }
    }

    private static SkinApiException busy() {
        return new SkinApiException(SkinApiException.Reason.STORAGE_UNAVAILABLE,
                "Storage is shutting down or saturated; the operation was rejected");
    }

    public boolean isAvailable() {
        return available;
    }

    public DatabaseSettings settings() {
        return settings;
    }

    // ------------------------------------------------------------- internals

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection connection) throws Exception;
    }

    /**
     * Marker wrapper so {@link #close()} can identify still-queued work and complete
     * its future exceptionally instead of dropping it silently.
     */
    private static final class SqlTask implements Runnable {
        private final CompletableFuture<?> future;
        private final Runnable delegate;

        SqlTask(CompletableFuture<?> future, Runnable delegate) {
            this.future = future;
            this.delegate = delegate;
        }

        @Override
        public void run() {
            delegate.run();
        }
    }

    private <T> CompletableFuture<T> submit(String label, SqlWork<T> work, boolean transactional) {
        CompletableFuture<T> future = new CompletableFuture<>();
        Runnable body = () -> {
            if (!available || dataSource == null) {
                future.completeExceptionally(new SkinApiException(
                        SkinApiException.Reason.STORAGE_UNAVAILABLE, "Storage unavailable (" + label + ")"));
                return;
            }
            try (Connection connection = dataSource.getConnection()) {
                if (transactional) {
                    boolean autoCommit = connection.getAutoCommit();
                    connection.setAutoCommit(false);
                    try {
                        T value = work.run(connection);
                        connection.commit();
                        future.complete(value);
                    } catch (Throwable error) {
                        connection.rollback();
                        throw error;
                    } finally {
                        connection.setAutoCommit(autoCommit);
                    }
                } else {
                    future.complete(work.run(connection));
                }
            } catch (Throwable error) {
                future.completeExceptionally(error instanceof SkinApiException api
                        ? api : new SkinApiException(SkinApiException.Reason.STORAGE_UNAVAILABLE,
                        label + " failed: " + error.getMessage(), error));
            }
        };
        try {
            executor.execute(new SqlTask(future, body));
        } catch (RejectedExecutionException rejected) {
            // Queue saturated or repository closed: fail fast, never run JDBC on the
            // calling thread, never drop the future silently.
            future.completeExceptionally(busy());
        }
        return future;
    }

    private <T> CompletableFuture<T> query(String label, SqlWork<T> work) {
        return submit(label, work, false);
    }

    private <T> CompletableFuture<T> transaction(String label, SqlWork<T> work) {
        return submit(label, work, true);
    }

    private long upsertTexture(Connection connection, SkinTexture texture) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(dialect.insertTextureIgnore())) {
            insert.setString(1, texture.value());
            insert.setString(2, texture.signature());
            insert.setString(3, texture.textureHash());
            insert.setString(4, texture.model().name());
            insert.setString(5, texture.textureUrl());
            insert.setLong(6, System.currentTimeMillis());
            insert.executeUpdate();
        }
        try (PreparedStatement select = connection.prepareStatement(dialect.selectTextureIdByHash())) {
            select.setString(1, texture.textureHash());
            try (ResultSet result = select.executeQuery()) {
                if (!result.next()) {
                    throw new SQLException("Texture row missing after insert");
                }
                return result.getLong(1);
            }
        }
    }

    private long upsertSkin(Connection connection, long textureId, SkinSourceType source, String sourceValue,
                            String name, SkinTexture texture) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(dialect.selectSkinId())) {
            select.setLong(1, textureId);
            select.setString(2, source.name());
            select.setString(3, sourceValue);
            select.setString(4, name == null ? "" : name);
            try (ResultSet result = select.executeQuery()) {
                if (result.next()) {
                    return result.getLong(1);
                }
            }
        }
        try (PreparedStatement insert = connection.prepareStatement(dialect.insertSkin(),
                Statement.RETURN_GENERATED_KEYS)) {
            insert.setLong(1, textureId);
            insert.setString(2, name == null ? "" : name);
            insert.setString(3, null);
            insert.setString(4, null);
            insert.setString(5, source.name());
            insert.setString(6, sourceValue);
            insert.setLong(7, System.currentTimeMillis());
            insert.executeUpdate();
            try (ResultSet keys = insert.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("Could not create skin row");
    }

    private int updatePlayer(Connection connection, UUID player, String username, long skinId, long now)
            throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(dialect.updatePlayerSelection())) {
            update.setString(1, username);
            update.setLong(2, skinId);
            update.setLong(3, now);
            update.setString(4, player.toString());
            return update.executeUpdate();
        }
    }

    private long playerRevision(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(dialect.selectPlayerRevision())) {
            statement.setString(1, player.toString());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    private long generatedKey(PreparedStatement insert, Connection connection, UUID player, String name)
            throws SQLException {
        try (ResultSet keys = insert.getGeneratedKeys()) {
            if (keys.next()) {
                return keys.getLong(1);
            }
        }
        // Some drivers do not return generated keys: look the row up.
        try (PreparedStatement select = connection.prepareStatement(dialect.selectLibraryEntryByName())) {
            select.setString(1, player.toString());
            select.setString(2, name);
            try (ResultSet result = select.executeQuery()) {
                if (result.next()) {
                    return result.getLong("id");
                }
            }
        }
        throw new SQLException("Could not resolve generated library entry id");
    }

    private static SkinLibraryEntry readLibraryEntry(ResultSet result) throws SQLException {
        String visibility = result.getString("visibility");
        return new SkinLibraryEntry(
                result.getLong("id"),
                result.getString("display_name"),
                readTexture(result),
                SkinSourceType.valueOf(result.getString("source_type")),
                result.getString("source_value"),
                "PUBLIC".equalsIgnoreCase(visibility),
                Instant.ofEpochMilli(result.getLong("created_at")));
    }

    private static SkinTexture readTexture(ResultSet result) throws SQLException {
        String model = result.getString("model");
        return new SkinTexture(
                result.getString("texture_value"),
                result.getString("texture_signature"),
                result.getString("texture_hash"),
                model == null ? SkinModel.CLASSIC : SkinModel.fromMetadata(model),
                result.getString("texture_url"));
    }

    private static boolean isDuplicate(SQLException error) {
        String state = error.getSQLState();
        int code = error.getErrorCode();
        return (state != null && state.startsWith("23")) || code == 1062 || code == 19;
    }
}
