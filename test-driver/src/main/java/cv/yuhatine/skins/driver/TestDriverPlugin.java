package cv.yuhatine.skins.driver;

import cv.yuhatine.skins.api.SkinApi;
import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.api.YuhaSkinsApi;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * CI-only driver: verifies the public API end-to-end inside a real Paper server.
 * It never ships as part of YuhaSkins.
 *
 * <p>Config ({@code plugins/YuhaSkinsTestDriver/driver.yml}): {@code live: true}
 * additionally exercises the live Mojang API (username lookup) and, with
 * {@code mineskin: true}, one real MineSkin generation.</p>
 */
public final class TestDriverPlugin extends JavaPlugin {

    private int passed;
    private int failed;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        boolean live = getConfig().getBoolean("live", true);
        boolean mineSkin = getConfig().getBoolean("mineskin", false);
        long delayTicks = getConfig().getLong("delay-ticks", 40);
        Bukkit.getScheduler().runTaskLater(this, () -> runAll(live, mineSkin), delayTicks);
    }

    private void runAll(boolean live, boolean mineSkin) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                YuhaSkinsApi api = Bukkit.getServicesManager().load(YuhaSkinsApi.class);
                check("api-service-registered", api != null);
                if (api == null) {
                    finish();
                    return;
                }
                check("api-version", api.version() != null && !api.version().isBlank());
                SkinApi skins = api.skins();
                UUID player = UUID.nameUUIDFromBytes("yuhaskins-driver".getBytes());

                // Validation paths never touch the network.
                expectFailure("invalid-username", skins.applyUsername(player, "bad name!"),
                        SkinApiException.Reason.INVALID_USERNAME);
                expectFailure("invalid-url", skins.applyUrl(player, "http://example.com/skin.png"),
                        SkinApiException.Reason.INVALID_URL);
                expectFailure("blocked-url", skins.applyUrl(player, "https://127.0.0.1/skin.png"),
                        SkinApiException.Reason.URL_NOT_ALLOWED);
                expectFailure("no-selection", skins.saveToLibrary(player, "x"),
                        SkinApiException.Reason.NO_SELECTION);

                if (live) {
                    SkinTexture texture = await(skins.resolveUsername("Notch"));
                    check("mojang-resolve-signed", texture != null && texture.isSigned());
                    check("mojang-resolve-host", texture != null && texture.textureUrl() != null
                            && texture.textureUrl().contains("textures.minecraft.net"));
                    check("mojang-resolve-model", texture != null && texture.model() != null);

                    SkinApplyResult applied = await(skins.applyUsername(player, "Notch"));
                    check("apply-username", applied == SkinApplyResult.APPLIED);
                    Optional<SkinSelection> selection = await(skins.selectedSkin(player));
                    check("selection-persisted", selection.isPresent()
                            && selection.get().source() == SkinSourceType.MOJANG
                            && selection.get().revision() == 1L
                            && selection.get().texture().textureHash().equals(texture.textureHash()));

                    SkinLibraryEntry saved = await(skins.saveToLibrary(player, "notch"));
                    check("library-save", saved != null && saved.name().equals("notch"));
                    SkinLibraryPage page = await(skins.libraryPage(player, 0, 10));
                    check("library-page", page.totalEntries() == 1 && page.entries().size() == 1
                            && page.entries().get(0).texture().isSigned());
                    await(skins.deleteFromLibrary(player, "notch"));
                    check("library-delete", await(skins.libraryPage(player, 0, 10)).totalEntries() == 0);

                    // Second apply increments the revision (cross-server sync signal).
                    check("revision-increment", await(skins.applyUsername(player, "Notch"))
                            == SkinApplyResult.APPLIED
                            && await(skins.selectedSkin(player)).orElseThrow().revision() == 2L);

                    await(skins.clear(player));
                    check("clear-selection", await(skins.selectedSkin(player)).isEmpty());

                    if (mineSkin) {
                        SkinTexture generated = await(skins.resolveUrl(texture.textureUrl()));
                        check("mineskin-generate", generated != null && generated.isSigned()
                                && generated.textureUrl().contains("textures.minecraft.net"));
                    }
                }
            } catch (Throwable error) {
                failed++;
                getLogger().severe("DRIVER: unexpected error: " + error);
                error.printStackTrace();
            }
            finish();
        });
    }

    private void finish() {
        getLogger().info("DRIVER: RESULT passed=" + passed + " failed=" + failed
                + (failed == 0 ? " -> DRIVER: PASS" : " -> DRIVER: FAIL"));
    }

    private void check(String name, boolean condition) {
        if (condition) {
            passed++;
            getLogger().info("DRIVER: ok " + name);
        } else {
            failed++;
            getLogger().severe("DRIVER: FAILED " + name);
        }
    }

    private void expectFailure(String name, CompletableFuture<?> future, SkinApiException.Reason reason) {
        try {
            await(future);
            check(name, false);
        } catch (CompletionException | IllegalStateException error) {
            Throwable cause = error;
            while (cause.getCause() != null && !(cause instanceof SkinApiException)) {
                cause = cause.getCause();
            }
            check(name, cause instanceof SkinApiException api && api.reason() == reason);
        }
    }

    private static <T> T await(CompletableFuture<T> future) {
        try {
            return future.get(120, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException error) {
            if (error.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new CompletionException(error.getCause());
        } catch (Exception error) {
            throw new CompletionException(error);
        }
    }
}
