package cv.yuhatine.skins.paper.scheduler;

import cv.yuhatine.skins.common.platform.PlatformScheduler;
import io.papermc.paper.ServerBuildInfo;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

/**
 * Paper/Folia scheduler.
 *
 * <p>On Folia there is no global "main thread"; region/entity/async schedulers are
 * used. On regular Paper the same API exists and behaves like the Bukkit
 * scheduler, so one code path serves both.</p>
 */
public final class PaperScheduler implements PlatformScheduler {

    private static final Key FOLIA_ID = Key.key("papermc", "folia");

    private final Plugin plugin;
    private final boolean folia;

    public PaperScheduler(Plugin plugin) {
        this.plugin = plugin;
        boolean detected;
        try {
            detected = ServerBuildInfo.buildInfo().isBrandCompatible(FOLIA_ID);
        } catch (Throwable error) {
            // Very old Paper: no ServerBuildInfo. Fall back to the class probe.
            try {
                Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
                detected = true;
            } catch (Throwable missing) {
                detected = false;
            }
        }
        this.folia = detected;
    }

    @Override
    public void async(Runnable task) {
        if (folia) {
            Bukkit.getAsyncScheduler().runNow(plugin, scheduled -> task.run());
        } else {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        }
    }

    @Override
    public void entity(Object entity, Runnable task) {
        if (entity instanceof Entity target) {
            if (folia) {
                target.getScheduler().run(plugin, scheduled -> task.run(), () -> { });
                return;
            }
        }
        global(task);
    }

    @Override
    public void global(Runnable task) {
        if (folia) {
            Bukkit.getGlobalRegionScheduler().run(plugin, scheduled -> task.run());
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    @Override
    public boolean isFolia() {
        return folia;
    }

    /** Runs a one-shot task on the given entity after {@code delayTicks} ticks. */
    public void entityDelayed(Object entity, Runnable task, long delayTicks) {
        if (entity instanceof Entity target && folia) {
            target.getScheduler().runDelayed(plugin, scheduled -> task.run(), () -> { },
                    Math.max(1L, delayTicks));
            return;
        }
        if (entity instanceof Entity target) {
            Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
    }

    public void asyncLater(Runnable task, long delayTicks) {
        if (folia) {
            Bukkit.getAsyncScheduler().runDelayed(plugin, scheduled -> task.run(),
                    Math.max(1L, delayTicks) * 50L, java.util.concurrent.TimeUnit.MILLISECONDS);
        } else {
            Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, task, Math.max(1L, delayTicks));
        }
    }

    /** Runs a repeating task; returns a handle usable for cancellation. */
    public Object repeating(Runnable task, long periodTicks) {
        if (folia) {
            return Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, scheduled -> task.run(),
                    1L, Math.max(1L, periodTicks));
        }
        return Bukkit.getScheduler().runTaskTimer(plugin, task, Math.max(1L, periodTicks),
                Math.max(1L, periodTicks));
    }

    public void cancel(Object handle) {
        if (handle instanceof io.papermc.paper.threadedregions.scheduler.ScheduledTask scheduledTask) {
            scheduledTask.cancel();
        } else if (handle instanceof org.bukkit.scheduler.BukkitTask bukkitTask) {
            bukkitTask.cancel();
        }
    }
}
