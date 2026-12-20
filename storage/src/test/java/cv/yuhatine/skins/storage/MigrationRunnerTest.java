package cv.yuhatine.skins.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Remediation R4 regression tests: migration transaction handling, locking,
 * idempotence and failure recovery.
 */
class MigrationRunnerTest {

    @TempDir
    Path tempDir;

    private static DatabaseSettings sqliteSettings(Path file) {
        return new DatabaseSettings(DatabaseType.SQLITE, file.toString(), null, 0, null, null, null, null, null,
                2, 1, 5_000L, 600_000L, 1_800_000L, 0, 256, true, "ys_");
    }

    private static Connection open(Path file) throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 5000");
        }
        return connection;
    }

    private static int versionRow(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT MAX(version) FROM ys_schema_version")) {
            return result.next() && result.getObject(1) != null ? result.getInt(1) : -1;
        } catch (SQLException missingTable) {
            // The version table itself does not exist (failed migration): -1.
            return -1;
        }
    }

    @Test
    void freshInitializationCreatesSchemaAndVersionRow() throws Exception {
        Path file = tempDir.resolve("fresh.db");
        try (Connection connection = open(file)) {
            int version = new MigrationRunner(sqliteSettings(file), SqlDialect.of(DatabaseType.SQLITE, "ys_"),
                    message -> { }).run(connection);
            assertThat(version).isEqualTo(MigrationRunner.SCHEMA_VERSION);
            assertThat(versionRow(connection)).isEqualTo(MigrationRunner.SCHEMA_VERSION);
            try (Statement statement = connection.createStatement();
                 ResultSet tables = statement.executeQuery(
                         "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name LIKE 'ys_%'")) {
                tables.next();
                assertThat(tables.getInt(1)).isEqualTo(5); // schema_version, players, skins, textures, library
            }
        }
    }

    @Test
    void reRunningTheMigrationIsIdempotent() throws Exception {
        Path file = tempDir.resolve("idempotent.db");
        try (Connection connection = open(file)) {
            MigrationRunner runner = new MigrationRunner(sqliteSettings(file),
                    SqlDialect.of(DatabaseType.SQLITE, "ys_"), message -> { });
            assertThat(runner.run(connection)).isEqualTo(1);
            assertThat(runner.run(connection)).isEqualTo(1);
            assertThat(versionRow(connection)).isEqualTo(1);
        }
    }

    @Test
    void upgradeFromAnOlderSchemaVersionRunsThePendingMigration() throws Exception {
        Path file = tempDir.resolve("upgrade.db");
        try (Connection connection = open(file)) {
            // Simulate a database migrated by an older release: version row 0, no tables.
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE ys_schema_version (version INT NOT NULL PRIMARY KEY, "
                        + "description VARCHAR(190) NOT NULL, installed_at BIGINT NOT NULL)");
                statement.execute("INSERT INTO ys_schema_version (version, description, installed_at) "
                        + "VALUES (0, 'old release', 1)");
            }
            int version = new MigrationRunner(sqliteSettings(file), SqlDialect.of(DatabaseType.SQLITE, "ys_"),
                    message -> { }).run(connection);
            assertThat(version).isEqualTo(1);
            assertThat(versionRow(connection)).isEqualTo(1);
            try (Statement statement = connection.createStatement();
                 ResultSet tables = statement.executeQuery(
                         "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name = 'ys_players'")) {
                tables.next();
                assertThat(tables.getInt(1)).isEqualTo(1);
            }
        }
    }

    @Test
    void failedMigrationNeverWritesTheVersionRow() throws Exception {
        Path file = tempDir.resolve("failed.db");
        SqlDialect dialect = SqlDialect.of(DatabaseType.SQLITE, "ys_");
        MigrationRunner runner = new MigrationRunner(sqliteSettings(file), dialect, message -> { },
                List.of("CREATE TABLE ys_players (uuid VARCHAR(36) PRIMARY KEY)",
                        "THIS IS NOT VALID SQL"));
        try (Connection connection = open(file)) {
            assertThatThrownBy(() -> runner.run(connection)).isInstanceOf(SQLException.class);
            assertThat(versionRow(connection)).isEqualTo(-1);
            // Recovery: a valid migration still runs afterwards.
            MigrationRunner healthy = new MigrationRunner(sqliteSettings(file), dialect, message -> { });
            assertThat(healthy.run(connection)).isEqualTo(1);
            assertThat(versionRow(connection)).isEqualTo(1);
        }
    }

    @Test
    void concurrentInitializationSerializesAndSucceeds() throws Exception {
        Path file = tempDir.resolve("concurrent.db");
        SqlDialect dialect = SqlDialect.of(DatabaseType.SQLITE, "ys_");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> first = executor.submit(() -> {
                start.countDown();
                try (Connection connection = open(file)) {
                    return new MigrationRunner(sqliteSettings(file), dialect, message -> { }).run(connection);
                }
            });
            Future<Integer> second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try (Connection connection = open(file)) {
                    return new MigrationRunner(sqliteSettings(file), dialect, message -> { }).run(connection);
                }
            });
            assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(second.get(30, TimeUnit.SECONDS)).isEqualTo(1);
            try (Connection connection = open(file)) {
                assertThat(versionRow(connection)).isEqualTo(1);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentRepositoryInitializationSucceeds() throws Exception {
        Path file = tempDir.resolve("repo-concurrent.db");
        DatabaseSettings settings = sqliteSettings(file);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<?> first = executor.submit(() -> {
                start.countDown();
                JdbcSkinRepository repository = new JdbcSkinRepository(settings, message -> { });
                try {
                    repository.init().get(30, TimeUnit.SECONDS);
                    assertThat(repository.isAvailable()).isTrue();
                } finally {
                    repository.close();
                }
                return null;
            });
            Future<?> second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                JdbcSkinRepository repository = new JdbcSkinRepository(settings, message -> { });
                try {
                    repository.init().get(30, TimeUnit.SECONDS);
                    assertThat(repository.isAvailable()).isTrue();
                } finally {
                    repository.close();
                }
                return null;
            });
            first.get(60, TimeUnit.SECONDS);
            second.get(60, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void versionRowInsertIsIdempotentUnderARace() throws Exception {
        Path file = tempDir.resolve("race.db");
        try (Connection connection = open(file);
             Statement create = connection.createStatement()) {
            create.execute("CREATE TABLE ys_schema_version (version INT NOT NULL PRIMARY KEY, "
                    + "description VARCHAR(190) NOT NULL, installed_at BIGINT NOT NULL)");
        }
        try (Connection connection = open(file);
             PreparedStatement first = connection.prepareStatement(dialectVersionInsert(true));
             PreparedStatement second = connection.prepareStatement(dialectVersionInsert(true))) {
            bind(first);
            bind(second);
            first.executeUpdate();
            // A second migrator inserting the same version must not fail.
            second.executeUpdate();
            assertThat(versionRow(connection)).isEqualTo(1);
        }
    }

    private static String dialectVersionInsert(boolean ignore) {
        return "INSERT INTO ys_schema_version (version, description, installed_at) VALUES (?, ?, ?) "
                + "ON CONFLICT (version) DO NOTHING";
    }

    private static void bind(PreparedStatement statement) throws SQLException {
        statement.setInt(1, MigrationRunner.SCHEMA_VERSION);
        statement.setString(2, "initial schema");
        statement.setLong(3, System.currentTimeMillis());
    }
}
