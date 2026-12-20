package cv.yuhatine.skins.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.common.storage.SkinRepository;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Remediation R3 regression tests: the storage executor uses a bounded queue and
 * rejects work by completing futures exceptionally — never silently, never on the
 * calling thread.
 */
class StorageExecutorTest {

    @TempDir
    Path tempDir;

    private JdbcSkinRepository newRepository(java.util.concurrent.ExecutorService executor) {
        DatabaseSettings settings = new DatabaseSettings(DatabaseType.SQLITE,
                tempDir.resolve("executor.db").toString(), null, 0, null, null, null, null, null,
                2, 1, 5_000L, 600_000L, 1_800_000L, 0, 1, true, "ys_");
        return new JdbcSkinRepository(settings, message -> { }, executor);
    }

    private static ThreadPoolExecutor oneWorkerQueueOne() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(1),
                task -> {
                    Thread thread = new Thread(task, "storage-test");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @Test
    void saturatedQueueRejectsWithExceptionalFutureWithoutBlockingCaller() throws Exception {
        ThreadPoolExecutor executor = oneWorkerQueueOne();
        JdbcSkinRepository repository = newRepository(executor);
        try {
            repository.init().get(20, TimeUnit.SECONDS);

            CountDownLatch workerBusy = new CountDownLatch(1);
            CountDownLatch workerReleased = new CountDownLatch(1);
            executor.execute(() -> {
                try {
                    workerBusy.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    workerReleased.countDown();
                }
            });
            // Give the executor a moment to pick up the blocking task (deterministic
            // because the queue has capacity 1: the next submit must queue, the one
            // after must be rejected regardless of scheduling).
            Thread.sleep(100);

            java.util.UUID player = java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
            var queued = repository.countLibrary(player);

            long start = System.nanoTime();
            var rejected = repository.countLibrary(player);
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

            // The rejected call completed exceptionally and returned immediately.
            assertThat(rejected).isCompletedExceptionally();
            assertThat(elapsedMillis).isLessThan(500L);
            assertThatThrownByIsStorageBusy(rejected);

            workerBusy.countDown();
            workerReleased.await(5, TimeUnit.SECONDS);
            // The queued operation executed normally once the worker freed up.
            assertThat(queued.get(10, TimeUnit.SECONDS)).isEqualTo(0L);
        } finally {
            repository.close();
            executor.shutdownNow();
        }
    }

    @Test
    void closeCompletesQueuedFuturesExceptionallyAndDoesNotLeakThem() throws Exception {
        ThreadPoolExecutor executor = oneWorkerQueueOne();
        JdbcSkinRepository repository = newRepository(executor);
        repository.init().get(20, TimeUnit.SECONDS);

        CountDownLatch workerBusy = new CountDownLatch(1);
        executor.execute(() -> {
            try {
                workerBusy.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        Thread.sleep(100);

        java.util.UUID player = java.util.UUID.fromString("22222222-2222-2222-2222-222222222222");
        var queuedFirst = repository.countLibrary(player);
        var queuedSecond = repository.countLibrary(player); // rejected immediately (queue full)

        repository.close(); // worker still busy: queuedFirst must be completed exceptionally

        assertThat(queuedSecond).isCompletedExceptionally();
        assertThat(queuedFirst).isCompletedExceptionally();
        assertThatThrownByIsStorageBusy(queuedFirst);
        assertThat(repository.isAvailable()).isFalse();

        workerBusy.countDown();
        executor.shutdownNow();
    }

    @Test
    void closeIsSafeWithoutPendingTasks() throws Exception {
        ThreadPoolExecutor executor = oneWorkerQueueOne();
        JdbcSkinRepository repository = newRepository(executor);
        repository.init().get(20, TimeUnit.SECONDS);
        repository.close();
        assertThat(repository.isAvailable()).isFalse();
        // A second close must not throw.
        repository.close();
        executor.shutdownNow();
    }

    private static void assertThatThrownByIsStorageBusy(java.util.concurrent.CompletableFuture<?> future) {
        try {
            future.get(5, TimeUnit.SECONDS);
            throw new AssertionError("expected the rejected future to complete exceptionally");
        } catch (Exception error) {
            Throwable cause = error;
            while (cause.getCause() != null && !(cause instanceof SkinApiException)) {
                cause = cause.getCause();
            }
            assertThat(cause).isInstanceOf(SkinApiException.class);
            assertThat(((SkinApiException) cause).reason())
                    .isEqualTo(SkinApiException.Reason.STORAGE_UNAVAILABLE);
        }
    }
}
