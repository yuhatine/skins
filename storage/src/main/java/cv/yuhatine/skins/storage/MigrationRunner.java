package cv.yuhatine.skins.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.function.Consumer;

/**
 * Schema migration runner with per-database migration locking and explicit
 * transaction handling.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>Only one instance migrates a given database at a time (SQLite
 *       {@code BEGIN IMMEDIATE}, MySQL {@code GET_LOCK}, PostgreSQL advisory xact
 *       lock).</li>
 *   <li>Where the database supports transactional DDL (SQLite, PostgreSQL) the whole
 *       migration — DDL and the version row — commits atomically or is rolled back.
 *       MySQL DDL cannot be transactional: each statement is atomic on its own and
 *       the version row is written only after every statement succeeded, so a failed
 *       migration is re-run safely on the next start (all DDL is
 *       {@code CREATE TABLE IF NOT EXISTS}).</li>
 *   <li>The version row is never written for a failed migration, and the insert is
 *       idempotent so a lost race between two instances cannot fail.</li>
 * </ul>
 */
final class MigrationRunner {

    static final int SCHEMA_VERSION = 1;

    private static final String MYSQL_LOCK_NAME = "yuhaskins_schema_migration";
    private static final String POSTGRES_LOCK_KEY = "yuhaskins_schema_migration";
    private static final int MYSQL_LOCK_TIMEOUT_SECONDS = 30;

    private final DatabaseSettings settings;
    private final SqlDialect dialect;
    private final Consumer<String> logger;
    private final List<String> ddlOverride;

    MigrationRunner(DatabaseSettings settings, SqlDialect dialect, Consumer<String> logger) {
        this(settings, dialect, logger, null);
    }

    /** Test constructor with explicit DDL statements (e.g. a deliberately broken one). */
    MigrationRunner(DatabaseSettings settings, SqlDialect dialect, Consumer<String> logger,
                    List<String> ddlOverride) {
        this.settings = settings;
        this.dialect = dialect;
        this.logger = logger == null ? message -> { } : logger;
        this.ddlOverride = ddlOverride;
    }

    /** Runs the migration, returning the schema version now present in the database. */
    int run(Connection connection) throws SQLException {
        return switch (settings.type()) {
            case SQLITE -> runSqlite(connection);
            case MYSQL -> runMysql(connection);
            case POSTGRESQL -> runPostgres(connection);
        };
    }

    /**
     * Enables WAL once. Converting the journal mode requires brief exclusive access,
     * so a concurrent migrator would get SQLITE_BUSY — check first, retry a few
     * times if the conversion actually has to happen, and skip when another
     * connection already switched the database to WAL.
     */
    private void ensureWal(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet mode = statement.executeQuery("PRAGMA journal_mode")) {
            if (mode.next() && "wal".equalsIgnoreCase(mode.getString(1))) {
                return; // already WAL (another migrator converted it)
            }
        }
        SQLException lastFailure = null;
        for (int attempt = 0; attempt < 10; attempt++) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode = WAL");
                return;
            } catch (SQLException busy) {
                lastFailure = busy; // another connection holds the database: retry
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw busy;
                }
            }
        }
        throw lastFailure;
    }

    private int runSqlite(Connection connection) throws SQLException {
        ensureWal(connection);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 5000");
        }
        boolean previousAutoCommit = connection.getAutoCommit();
        try (Statement statement = connection.createStatement()) {
            // Serialises concurrent migrators (waits up to busy_timeout).
            statement.execute("BEGIN IMMEDIATE");
            applyDdl(connection);
            upsertVersion(connection, System.currentTimeMillis());
            statement.execute("COMMIT");
        } catch (Throwable failure) {
            try (Statement rollback = connection.createStatement()) {
                rollback.execute("ROLLBACK");
            } catch (SQLException suppressed) {
                failure.addSuppressed(suppressed);
            }
            throw failure;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
        return readVersion(connection);
    }

    private int runPostgres(Connection connection) throws SQLException {
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            // Transaction-scoped advisory lock: released by commit/rollback.
            statement.execute("SELECT pg_advisory_xact_lock(hashtext('" + POSTGRES_LOCK_KEY + "'))");
            applyDdl(connection);
            upsertVersion(connection, System.currentTimeMillis());
            connection.commit();
        } catch (Throwable failure) {
            try {
                connection.rollback();
            } catch (SQLException suppressed) {
                failure.addSuppressed(suppressed);
            }
            throw failure;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
        return readVersion(connection);
    }

    private int runMysql(Connection connection) throws SQLException {
        boolean lockAcquired = false;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT GET_LOCK('" + MYSQL_LOCK_NAME + "', " + MYSQL_LOCK_TIMEOUT_SECONDS + ")")) {
            if (!result.next() || result.getInt(1) != 1) {
                throw new SQLException("Could not acquire the MySQL migration lock after "
                        + MYSQL_LOCK_TIMEOUT_SECONDS + "s (another instance may be migrating); "
                        + "storage will retry on the next start");
            }
            lockAcquired = true;
        }
        if (!lockAcquired) {
            throw new SQLException("Migration lock unavailable");
        }
        try {
            // MySQL DDL is non-transactional: every statement is atomic on its own and
            // all statements are CREATE TABLE IF NOT EXISTS, so a failure mid-way
            // leaves a re-runnable state and the version row is written only after
            // the last statement succeeded.
            applyDdl(connection);
            upsertVersion(connection, System.currentTimeMillis());
        } finally {
            try (Statement unlock = connection.createStatement()) {
                unlock.execute("SELECT RELEASE_LOCK('" + MYSQL_LOCK_NAME + "')");
            } catch (SQLException suppressed) {
                logger.accept("Storage: releasing the MySQL migration lock failed: " + suppressed.getMessage());
            }
        }
        return readVersion(connection);
    }

    private void applyDdl(Connection connection) throws SQLException {
        List<String> statements = ddlOverride != null ? ddlOverride : dialect.createTableStatements();
        for (String statement : statements) {
            try (Statement statementHandle = connection.createStatement()) {
                statementHandle.execute(statement);
            }
        }
    }

    private void upsertVersion(Connection connection, long installedAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(dialect.insertSchemaVersionIgnore())) {
            insert.setInt(1, SCHEMA_VERSION);
            insert.setString(2, "initial schema");
            insert.setLong(3, installedAt);
            insert.executeUpdate();
        }
        logger.accept("Storage: migrated to schema version " + SCHEMA_VERSION);
    }

    private int readVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(dialect.selectSchemaVersion())) {
            Integer current = result.next() ? (Integer) result.getObject(1) : null;
            return current == null ? SCHEMA_VERSION : Math.max(current, SCHEMA_VERSION);
        }
    }
}
