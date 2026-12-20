package cv.yuhatine.skins.common.skin;

import cv.yuhatine.skins.api.SkinApi;
import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinChangeEvent;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.net.MineSkinClient;
import cv.yuhatine.skins.common.net.MojangClient;
import cv.yuhatine.skins.common.storage.SkinRepository;
import cv.yuhatine.skins.common.validate.SkinUrlValidator;
import cv.yuhatine.skins.common.validate.UsernameValidator;
import cv.yuhatine.skins.common.validate.ValidationResult;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Platform-neutral orchestrator: validation → external APIs (cached) →
 * persistence → platform apply callback.
 *
 * <p>Contract:</p>
 * <ul>
 *   <li>never blocks the caller thread;</li>
 *   <li>one in-flight change request per player (second request fails fast with
 *       {@code REQUEST_IN_PROGRESS});</li>
 *   <li>join-time sync only applies when the database revision is newer than the
 *       revision already applied in this session, so a stale cache can never win.</li>
 * </ul>
 */
public final class SkinService implements SkinApi {

    private final SkinRepository repository;
    private final MojangClient mojang;
    private final MineSkinClient mineSkin;
    private final SkinCaches caches;
    private final SkinUrlValidator urlValidator;
    private final Executor applyExecutor;
    private final SkinApplyTarget applyTarget;
    private final SkinChangeListener changeListener;
    private final Set<String> extraTextureHosts;

    /**
     * Atomic per-player request reservations. A slot is claimed before any work runs
     * and released (keyed removal) exactly by its owning operation, so an old
     * completion can never remove a newer reservation. Slots are
     * {@code CompletableFuture<Void>} — no unchecked casts between operation types.
     */
    private final Map<UUID, CompletableFuture<Void>> reservations = new ConcurrentHashMap<>();
    private final Map<UUID, Long> appliedRevisions = new ConcurrentHashMap<>();

    public SkinService(SkinRepository repository, MojangClient mojang, MineSkinClient mineSkin,
                       SkinCaches caches, SkinUrlValidator urlValidator,
                       Executor applyExecutor, SkinApplyTarget applyTarget,
                       SkinChangeListener changeListener, Set<String> extraTextureHosts) {
        this.repository = repository;
        this.mojang = mojang;
        this.mineSkin = mineSkin;
        this.caches = caches;
        this.urlValidator = urlValidator;
        this.applyExecutor = applyExecutor;
        this.applyTarget = applyTarget;
        this.changeListener = changeListener;
        this.extraTextureHosts = extraTextureHosts;
    }

    // ------------------------------------------------------------------ api

    @Override
    public CompletableFuture<SkinTexture> resolveUsername(String username) {
        ValidationResult validation = UsernameValidator.validate(username);
        if (!validation.valid()) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.INVALID_USERNAME, "Invalid username: " + username));
        }
        String key = username.toLowerCase(Locale.ROOT);
        return caches.nameToUuid()
                .getOrLoad(key, k -> mojang.nameToUuid(k).exceptionallyCompose(error -> {
                    Throwable cause = unwrap(error);
                    if (cause instanceof SkinApiException api
                            && api.reason() == SkinApiException.Reason.PLAYER_NOT_FOUND) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return CompletableFuture.failedFuture(error);
                }))
                .thenCompose(maybeUuid -> {
                    if (maybeUuid == null) {
                        throw new CompletionException(new SkinApiException(
                                SkinApiException.Reason.PLAYER_NOT_FOUND, "Player not found: " + username));
                    }
                    return caches.profileTextures().getOrLoad(maybeUuid, mojang::profileTextures);
                });
    }

    @Override
    public CompletableFuture<SkinTexture> resolveUrl(String url) {
        // Stage 1 (this thread): pure syntax checks — no I/O, no blocking.
        ValidationResult syntax = urlValidator.validateSyntax(url);
        if (!syntax.valid()) {
            SkinApiException.Reason reason = mapUrlReason(syntax.reason());
            return CompletableFuture.failedFuture(new SkinApiException(reason,
                    "Rejected URL (" + syntax.reason() + "): " + truncate(url)));
        }
        // Stage 2 (DNS executor): resolution with a hard timeout; never blocks the
        // calling thread (GUI click / command handler).
        return urlValidator.validateDnsAsync(syntax.host())
                .thenCompose(dnsResult -> {
                    if (!dnsResult.valid()) {
                        SkinApiException.Reason reason = mapUrlReason(dnsResult.reason());
                        return CompletableFuture.<SkinTexture>failedFuture(new SkinApiException(reason,
                                "Rejected URL (" + dnsResult.reason() + "): " + truncate(url)));
                    }
                    return caches.urlTextures().getOrLoad(url.trim(), mineSkin::generateFromUrl);
                });
    }

    private static SkinApiException.Reason mapUrlReason(ValidationResult.Reason reason) {
        return switch (reason) {
            case BLANK, TOO_LONG, INVALID_URL, MISSING_HOST, UNSUPPORTED_SCHEME,
                    CREDENTIALS_IN_URL, UNSUPPORTED_PORT -> SkinApiException.Reason.INVALID_URL;
            case DNS_FAILURE -> SkinApiException.Reason.DNS_FAILURE;
            default -> SkinApiException.Reason.URL_NOT_ALLOWED;
        };
    }

    @Override
    public CompletableFuture<SkinApplyResult> applyUsername(UUID player, String username) {
        ValidationResult validation = UsernameValidator.validate(username);
        if (!validation.valid()) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.INVALID_USERNAME, "Invalid username: " + username));
        }
        return singleFlight(player, () -> resolveUsername(username)
                .thenCompose(texture -> persistAndApply(player, null, SkinSourceType.MOJANG, username, texture,
                        cv.yuhatine.skins.api.SkinChangeCause.USER_USERNAME)));
    }

    @Override
    public CompletableFuture<SkinApplyResult> applyUrl(UUID player, String url) {
        return singleFlight(player, () -> resolveUrl(url)
                .thenCompose(texture -> persistAndApply(player, null, SkinSourceType.MINESKIN_URL,
                        truncate(url, 200), texture, cv.yuhatine.skins.api.SkinChangeCause.USER_URL)));
    }

    /** Persists and applies a validated Bedrock-converted texture (Tier 1). */
    public CompletableFuture<SkinApplyResult> applyBedrock(UUID player, String gamertag, SkinTexture texture) {
        String label = gamertag == null || gamertag.isBlank() ? "bedrock" : gamertag;
        return singleFlight(player, () -> persistAndApply(player, null, SkinSourceType.BEDROCK, label, texture,
                cv.yuhatine.skins.api.SkinChangeCause.BEDROCK));
    }

    /** Applies one of the player's own saved library entries. */
    public CompletableFuture<SkinApplyResult> applyLibraryEntry(UUID player, String name) {
        return singleFlight(player, () -> repository.findLibraryEntry(player, name)
                .thenCompose(maybeEntry -> {
                    if (maybeEntry.isEmpty()) {
                        throw new CompletionException(new SkinApiException(
                                SkinApiException.Reason.LIBRARY_ENTRY_NOT_FOUND,
                                "Library entry not found: " + name));
                    }
                    SkinLibraryEntry entry = maybeEntry.get();
                    return persistAndApply(player, null, SkinSourceType.LIBRARY, entry.name(), entry.texture(),
                            cv.yuhatine.skins.api.SkinChangeCause.USER_LIBRARY);
                }));
    }

    @Override
    public CompletableFuture<Void> clear(UUID player) {
        return singleFlight(player, () -> repository.clearSelection(player)
                .thenCompose(v -> runOnApplyExecutor(() -> applyTarget.clear(player)))
                .thenApply(v -> {
                    appliedRevisions.remove(player);
                    caches.selectionCache().invalidate(player);
                    return null;
                }));
    }

    @Override
    public CompletableFuture<Optional<SkinSelection>> selectedSkin(UUID player) {
        return repository.findSelection(player);
    }

    @Override
    public CompletableFuture<SkinLibraryPage> libraryPage(UUID player, int page, int pageSize) {
        return repository.libraryPage(player, page, pageSize);
    }

    @Override
    public CompletableFuture<SkinLibraryEntry> saveToLibrary(UUID player, String name) {
        if (name == null || name.isBlank() || name.length() > 24) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.INVALID_USERNAME, "Invalid library name"));
        }
        String clean = name.trim();
        // Library writes are state-changing per-player operations, so they share the
        // same single-flight reservation as skin changes.
        return singleFlight(player, () -> repository.findSelection(player)
                .thenCompose(maybeSelection -> {
                    if (maybeSelection.isEmpty()) {
                        throw new CompletionException(new SkinApiException(
                                SkinApiException.Reason.NO_SELECTION, "No skin selected to save"));
                    }
                    SkinSelection selection = maybeSelection.get();
                    return repository.saveLibraryEntry(player, clean, selection.texture(),
                            selection.source(), selection.sourceValue());
                }));
    }

    @Override
    public CompletableFuture<Void> deleteFromLibrary(UUID player, String name) {
        return singleFlight(player, () -> repository.deleteLibraryEntry(player, name));
    }

    // ------------------------------------------------------------- sync path

    /**
     * Applies the stored selection on join/server switch when it is newer than what
     * this session has already applied. Safe to call from an async thread.
     */
    public CompletableFuture<SkinApplyResult> syncOnJoin(UUID player) {
        return repository.findSelection(player)
                .thenCompose(maybeSelection -> {
                    if (maybeSelection.isEmpty()) {
                        return CompletableFuture.completedFuture(SkinApplyResult.NO_SELECTION);
                    }
                    SkinSelection selection = maybeSelection.get();
                    long applied = appliedRevisions.getOrDefault(player, Long.MIN_VALUE);
                    if (applied >= selection.revision()) {
                        return CompletableFuture.completedFuture(SkinApplyResult.UNCHANGED);
                    }
                    return applyAndRecord(selection, cv.yuhatine.skins.api.SkinChangeCause.JOIN_SYNC);
                });
    }

    /** Revision already applied in this session (for diagnostics/tests). */
    public Optional<Long> appliedRevision(UUID player) {
        return Optional.ofNullable(appliedRevisions.get(player));
    }

    /**
     * Drops session state for a disconnected player. Reservations are deliberately
     * <b>not</b> cleared: an in-flight operation always runs to completion and
     * releases its own slot, so clearing here could allow an overlapping request.
     */
    public void forgetPlayer(UUID player) {
        appliedRevisions.remove(player);
        caches.selectionCache().invalidate(player);
    }

    public SkinCaches caches() {
        return caches;
    }

    // ------------------------------------------------------------ internals

    private CompletableFuture<SkinApplyResult> persistAndApply(UUID player, String username,
                                                              SkinSourceType source, String sourceValue,
                                                              SkinTexture texture, cv.yuhatine.skins.api.SkinChangeCause cause) {
        return repository.select(player, username, source, sourceValue, texture)
                .thenCompose(selection -> applyAndRecord(selection, cause));
    }

    private CompletableFuture<SkinApplyResult> applyAndRecord(SkinSelection selection,
                                                             cv.yuhatine.skins.api.SkinChangeCause cause) {
        return runOnApplyExecutor(() -> applyTarget.apply(selection.player(), selection.texture(),
                        selection.revision(), cause))
                .thenApply(v -> {
                    appliedRevisions.put(selection.player(), selection.revision());
                    caches.selectionCache().put(selection.player(), selection.texture());
                    if (changeListener != null) {
                        try {
                            changeListener.onSkinChanged(new SkinChangeEvent(selection.player(), selection.texture(),
                                    selection.source(), selection.sourceValue(), selection.revision(), cause));
                        } catch (RuntimeException ignored) {
                            // A listener failure must never break a skin change.
                        }
                    }
                    return SkinApplyResult.APPLIED;
                });
    }

    private CompletableFuture<Void> runOnApplyExecutor(Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        try {
            applyExecutor.execute(() -> {
                try {
                    task.run();
                    future.complete(null);
                } catch (Throwable error) {
                    future.completeExceptionally(error);
                }
            });
        } catch (Throwable error) {
            future.completeExceptionally(error);
        }
        return future;
    }

    private <T> CompletableFuture<T> singleFlight(UUID player,
                                                 java.util.function.Supplier<CompletableFuture<T>> action) {
        CompletableFuture<Void> slot = claimReservation(player);
        if (slot == null) {
            return CompletableFuture.failedFuture(new SkinApiException(
                    SkinApiException.Reason.REQUEST_IN_PROGRESS, "Another skin request is in progress"));
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        CompletableFuture<T> created;
        try {
            created = action.get();
        } catch (Throwable syncFailure) {
            // The action failed before producing a future: release the reservation and
            // surface a typed error instead of leaving the slot stuck.
            releaseReservation(player, slot);
            result.completeExceptionally(unwrapToApi(syncFailure));
            return result;
        }
        created.whenComplete((value, error) -> {
            releaseReservation(player, slot);
            if (error != null) {
                result.completeExceptionally(unwrapToApi(error));
            } else {
                result.complete(value);
            }
        });
        return result;
    }

    /**
     * Atomically claims the player's request slot, or returns {@code null} when an
     * operation is already in flight. Never runs the action here (no blocking work
     * inside map callbacks).
     */
    CompletableFuture<Void> claimReservation(UUID player) {
        while (true) {
            CompletableFuture<Void> existing = reservations.get(player);
            if (existing == null) {
                CompletableFuture<Void> slot = new CompletableFuture<>();
                if (reservations.putIfAbsent(player, slot) == null) {
                    return slot;
                }
                continue; // lost a race to another claimant; retry
            }
            if (existing.isDone()) {
                // Completed slot still mapped (release not finished yet): take over.
                if (reservations.remove(player, existing)) {
                    continue;
                }
                continue; // someone else took it over; retry
            }
            return null; // busy
        }
    }

    /** Releases this operation's own slot. Keyed removal: stale releases are no-ops. */
    void releaseReservation(UUID player, CompletableFuture<Void> slot) {
        slot.complete(null);
        reservations.remove(player, slot);
    }

    static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof java.util.concurrent.ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static Throwable unwrapToApi(Throwable error) {
        Throwable cause = unwrap(error);
        if (cause instanceof SkinApiException api) {
            return api;
        }
        return new SkinApiException(SkinApiException.Reason.INTERNAL, "Skin operation failed", cause);
    }

    private static String truncate(String value) {
        return truncate(value, 64);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }
}
