package cv.yuhatine.skins.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Runs the full repository contract against a real MySQL 8 container.
 * Skipped automatically when Docker is not available (for example in the
 * 4 GiB development sandbox); runs in GitHub Actions.
 */
@Testcontainers(disabledWithoutDocker = true)
class MysqlRepositoryTest extends SkinRepositoryContractTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("yuhaskins")
            .withUsername("yuhaskins")
            .withPassword("yuhaskins");

    @Override
    protected JdbcSkinRepository newRepository() {
        DatabaseSettings settings = new DatabaseSettings(DatabaseType.MYSQL, null,
                MYSQL.getHost(), MYSQL.getMappedPort(3306), MYSQL.getDatabaseName(), null,
                MYSQL.getUsername(), MYSQL.getPassword(),
                "useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8&serverTimezone=UTC",
                4, 1, 10_000L, 600_000L, 1_800_000L, 0, 256, true, "ys_");
        return new JdbcSkinRepository(settings, message -> System.out.println("[mysql] " + message));
    }

    @BeforeEach
    void start() throws Exception {
        setUp();   // creates the schema (idempotent)
        clean();   // then reset rows left by previous test methods
    }

    /** The container is shared across test methods: reset the tables each time. */
    private void clean() throws Exception {
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             java.sql.Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM ys_library");
            statement.execute("DELETE FROM ys_players");
            statement.execute("DELETE FROM ys_skins");
            statement.execute("DELETE FROM ys_skin_textures");
        }
    }

    @AfterEach
    void stop() {
        tearDown();
    }
}
