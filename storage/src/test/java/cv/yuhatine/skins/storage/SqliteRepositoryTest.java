package cv.yuhatine.skins.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteRepositoryTest extends SkinRepositoryContractTest {

    @TempDir
    Path tempDir;

    @Override
    protected JdbcSkinRepository newRepository() {
        DatabaseSettings settings = new DatabaseSettings(DatabaseType.SQLITE,
                tempDir.resolve("yuhaskins.db").toString(), null, 0, null, null, null, null, null,
                4, 1, 5_000L, 600_000L, 1_800_000L, 0, 256, true, "ys_");
        return new JdbcSkinRepository(settings, message -> System.out.println("[storage] " + message));
    }

    @BeforeEach
    void start() throws Exception {
        setUp();
    }

    @AfterEach
    void stop() throws Exception {
        tearDown();
    }

    @Test
    void missingFilePathIsReportedAsUnavailableInsteadOfCrashing() throws Exception {
        DatabaseSettings broken = new DatabaseSettings(DatabaseType.SQLITE,
                "/nonexistent-dir/forbidden/yuhaskins.db", null, 0, null, null, null, null, null,
                2, 1, 2_000L, 600_000L, 1_800_000L, 0, 256, true, "ys_");
        JdbcSkinRepository repo = new JdbcSkinRepository(broken, message -> { });
        try {
            repo.init().get(20, TimeUnit.SECONDS);
            assertThat(repo.isAvailable()).isFalse();
            cv.yuhatine.skins.common.storage.SkinRepository.StorageStatus status = repo.status().get(10, TimeUnit.SECONDS);
            assertThat(status.available()).isFalse();
            try {
                repo.findSelection(java.util.UUID.randomUUID()).get(10, TimeUnit.SECONDS);
                throw new AssertionError("expected storage-unavailable failure");
            } catch (Exception error) {
                Throwable cause = error;
                while (cause.getCause() != null && !(cv.yuhatine.skins.api.SkinApiException.class.isInstance(cause))) {
                    cause = cause.getCause();
                }
                assertThat(cause).isInstanceOf(cv.yuhatine.skins.api.SkinApiException.class);
            }
        } finally {
            repo.close();
        }
    }

    @Test
    void initIsIdempotent() throws Exception {
        JdbcSkinRepository again = newRepository();
        try {
            again.init().get(20, TimeUnit.SECONDS);
            again.init().get(20, TimeUnit.SECONDS);
            assertThat(again.status().get(10, TimeUnit.SECONDS).available()).isTrue();
        } finally {
            again.close();
        }
    }

    @Test
    void customTablePrefixIsHonoured() throws Exception {
        DatabaseSettings settings = new DatabaseSettings(DatabaseType.SQLITE,
                tempDir.resolve("prefixed.db").toString(), null, 0, null, null, null, null, null,
                2, 1, 5_000L, 600_000L, 1_800_000L, 0, 256, true, "custom_");
        JdbcSkinRepository repo = new JdbcSkinRepository(settings, message -> { });
        try {
            repo.init().get(20, TimeUnit.SECONDS);
            assertThat(repo.status().get(10, TimeUnit.SECONDS).schemaVersion()).isEqualTo(1);
        } finally {
            repo.close();
        }
    }
}
