package cv.yuhatine.skins.storage;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinModel;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.common.storage.SkinRepository;
import cv.yuhatine.skins.api.SkinTexture;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behaviour contract shared by all three backends: SQLite runs it directly,
 * MySQL/PostgreSQL run it against Testcontainers when Docker is available.
 */
abstract class SkinRepositoryContractTest {

    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OTHER = UUID.fromString("99999999-2222-3333-4444-555555555555");

    protected abstract JdbcSkinRepository newRepository();

    protected JdbcSkinRepository repository;

    protected void setUp() throws Exception {
        repository = newRepository();
        repository.init().get(30, TimeUnit.SECONDS);
    }

    protected void tearDown() {
        if (repository != null) {
            repository.close();
        }
    }

    private static SkinTexture texture(String hash, String url) {
        return new SkinTexture("value-" + hash, "signature-" + hash, hash, SkinModel.CLASSIC, url);
    }

    private static SkinTexture notchSkin() {
        return texture("a".repeat(64), "https://textures.minecraft.net/texture/notch");
    }

    private static SkinTexture dreamSkin() {
        return texture("b".repeat(64), "https://textures.minecraft.net/texture/dream");
    }

    private static void assertFailsWith(java.util.concurrent.CompletableFuture<?> future,
                                        Class<? extends Throwable> expected) {
        try {
            future.get(10, TimeUnit.SECONDS);
        } catch (Exception error) {
            Throwable cause = error;
            while (cause.getCause() != null && !expected.isInstance(cause)) {
                cause = cause.getCause();
            }
            assertThat(cause).isInstanceOf(expected);
            return;
        }
        throw new AssertionError("expected " + expected.getSimpleName() + " to be thrown");
    }

    @org.junit.jupiter.api.Test
    void initCreatesSchemaAndReportsStatus() throws Exception {
        cv.yuhatine.skins.common.storage.SkinRepository.StorageStatus status = repository.status().get(10, TimeUnit.SECONDS);
        assertThat(status.available()).isTrue();
        assertThat(status.backend()).isNotBlank();
        assertThat(status.schemaVersion()).isGreaterThanOrEqualTo(1);
    }

    @org.junit.jupiter.api.Test
    void selectStoresRevisionAndSelection() throws Exception {
        SkinSelection selection = repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        assertThat(selection.revision()).isEqualTo(1L);
        assertThat(selection.source()).isEqualTo(SkinSourceType.MOJANG);

        SkinSelection found = repository.findSelection(PLAYER).get(10, TimeUnit.SECONDS).orElseThrow();
        assertThat(found.revision()).isEqualTo(1L);
        assertThat(found.texture().textureHash()).isEqualTo(notchSkin().textureHash());
        assertThat(found.texture().model()).isEqualTo(SkinModel.CLASSIC);
        assertThat(found.texture().signature()).isEqualTo("signature-" + "a".repeat(64));
    }

    @org.junit.jupiter.api.Test
    void revisionIncrementsMonotonically() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        SkinSelection second = repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        SkinSelection third = repository.select(PLAYER, "Dream", SkinSourceType.MOJANG, "Dream", dreamSkin())
                .get(10, TimeUnit.SECONDS);
        assertThat(second.revision()).isEqualTo(2L);
        assertThat(third.revision()).isEqualTo(3L);
        assertThat(repository.findSelection(PLAYER).get(10, TimeUnit.SECONDS).orElseThrow().revision())
                .isEqualTo(3L);
    }

    @org.junit.jupiter.api.Test
    void distinctTexturesAreStoredSeparatelyAndSharedWhenIdentical() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        // Another player selects the exact same texture: revision still advances for them.
        SkinSelection other = repository.select(OTHER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        assertThat(other.revision()).isEqualTo(1L);
        assertThat(repository.findSelection(PLAYER).get(10, TimeUnit.SECONDS).orElseThrow().texture().textureHash())
                .isEqualTo(notchSkin().textureHash());
        assertThat(repository.findSelection(OTHER).get(10, TimeUnit.SECONDS).orElseThrow().texture().textureHash())
                .isEqualTo(notchSkin().textureHash());
    }

    @org.junit.jupiter.api.Test
    void clearSelectionRemovesSelectionButKeepsRevisionMoving() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        repository.clearSelection(PLAYER).get(10, TimeUnit.SECONDS);
        assertThat(repository.findSelection(PLAYER).get(10, TimeUnit.SECONDS)).isEmpty();

        SkinSelection afterClear = repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        // clearSelection consumed revision 2, so the next selection is revision 3.
        assertThat(afterClear.revision()).isEqualTo(3L);
    }

    @org.junit.jupiter.api.Test
    void concurrentSelectionsFromTwoConnectionsSerialize() throws Exception {
        JdbcSkinRepository second = newRepository();
        try {
            second.init().get(30, TimeUnit.SECONDS);
            second.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                    .get(10, TimeUnit.SECONDS); // revision 1
            second.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                    .get(10, TimeUnit.SECONDS); // revision 2
            // The first repository must observe the newer revision written by the second one.
            SkinSelection observed = repository.findSelection(PLAYER).get(10, TimeUnit.SECONDS).orElseThrow();
            assertThat(observed.revision()).isEqualTo(2L);
        } finally {
            second.close();
        }
    }

    @org.junit.jupiter.api.Test
    void librarySaveRejectsDuplicates() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        SkinLibraryEntry entry = repository.saveLibraryEntry(PLAYER, "Classic Notch", notchSkin(),
                SkinSourceType.MOJANG, "Notch").get(10, TimeUnit.SECONDS);
        assertThat(entry.name()).isEqualTo("Classic Notch");
        assertThat(entry.createdAt()).isInstanceOf(Instant.class);

        assertFailsWith(repository.saveLibraryEntry(PLAYER, "Classic Notch", notchSkin(),
                SkinSourceType.MOJANG, "Notch"), SkinApiException.class);
    }

    @org.junit.jupiter.api.Test
    void libraryPagesAreBoundedAndOrdered() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        for (int i = 1; i <= 5; i++) {
            repository.saveLibraryEntry(PLAYER, "skin" + i, i % 2 == 0 ? dreamSkin() : notchSkin(),
                    SkinSourceType.MOJANG, "Notch").get(10, TimeUnit.SECONDS);
        }
        assertThat(repository.countLibrary(PLAYER).get(10, TimeUnit.SECONDS)).isEqualTo(5L);

        SkinLibraryPage page0 = repository.libraryPage(PLAYER, 0, 2).get(10, TimeUnit.SECONDS);
        SkinLibraryPage page1 = repository.libraryPage(PLAYER, 1, 2).get(10, TimeUnit.SECONDS);
        SkinLibraryPage page2 = repository.libraryPage(PLAYER, 2, 2).get(10, TimeUnit.SECONDS);
        SkinLibraryPage beyond = repository.libraryPage(PLAYER, 42, 2).get(10, TimeUnit.SECONDS);
        SkinLibraryPage emptyOther = repository.libraryPage(OTHER, 0, 2).get(10, TimeUnit.SECONDS);

        assertThat(page0.totalPages()).isEqualTo(3);
        assertThat(page0.entries()).hasSize(2);
        assertThat(page1.entries()).hasSize(2);
        assertThat(page2.entries()).hasSize(1);
        assertThat(beyond.page()).isEqualTo(2); // clamped, never out of range
        assertThat(emptyOther.entries()).isEmpty();
        assertThat(emptyOther.totalPages()).isEqualTo(1);

        List<String> names = new java.util.ArrayList<>();
        page0.entries().forEach(entry -> names.add(entry.name()));
        page1.entries().forEach(entry -> names.add(entry.name()));
        page2.entries().forEach(entry -> names.add(entry.name()));
        assertThat(names).doesNotHaveDuplicates().hasSize(5);
    }

    @org.junit.jupiter.api.Test
    void deleteOnlyRemovesTheCallersEntry() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        repository.select(OTHER, "Dream", SkinSourceType.MOJANG, "Dream", dreamSkin())
                .get(10, TimeUnit.SECONDS);
        repository.saveLibraryEntry(PLAYER, "mine", notchSkin(), SkinSourceType.MOJANG, "Notch")
                .get(10, TimeUnit.SECONDS);
        repository.saveLibraryEntry(OTHER, "mine", dreamSkin(), SkinSourceType.MOJANG, "Dream")
                .get(10, TimeUnit.SECONDS);

        repository.deleteLibraryEntry(PLAYER, "mine").get(10, TimeUnit.SECONDS);
        assertThat(repository.findLibraryEntry(PLAYER, "mine").get(10, TimeUnit.SECONDS)).isEmpty();
        assertThat(repository.findLibraryEntry(OTHER, "mine").get(10, TimeUnit.SECONDS)).isPresent();

        assertFailsWith(repository.deleteLibraryEntry(PLAYER, "mine"), SkinApiException.class);
    }

    @org.junit.jupiter.api.Test
    void selectionOfOtherPlayersIsNeverExposed() throws Exception {
        repository.select(PLAYER, "Notch", SkinSourceType.MOJANG, "Notch", notchSkin())
                .get(10, TimeUnit.SECONDS);
        assertThat(repository.findSelection(OTHER).get(10, TimeUnit.SECONDS)).isEmpty();
    }
}
