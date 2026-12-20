package cv.yuhatine.skins.paper.packet;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PacketEvents integration: client-side refresh verification and corrective refresh.
 *
 * <p>PacketEvents is bundled and initialised by YuhaSkins. It is <b>not</b> used to
 * mutate profiles — Paper's {@code PlayerProfile} API does that. A single
 * read-only {@code MONITOR} listener is registered only while a refresh is being
 * verified and is unregistered as soon as no refresh is pending, so the idle server
 * runs no packet callbacks at all.</p>
 *
 * <p>Listener callback rules: no I/O, no database, no HTTP, no logging; the only
 * work is checking whether a sent {@code PLAYER_INFO_UPDATE} mentions one of the
 * pending UUIDs (O(1) hash-set lookup).</p>
 */
public final class PacketEventsBridge {

    private final Plugin plugin;
    private final PaperScheduler scheduler;
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();
    private final PacketListenerAbstract listener = new RefreshListener();

    private volatile boolean available;
    private boolean listenerRegistered;

    public PacketEventsBridge(Plugin plugin, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
    }

    /** Initialises the bundled PacketEvents API. Failure never disables the plugin. */
    public void init() {
        try {
            PacketEvents.setAPI(SpigotPacketEventsBuilder.build(plugin));
            PacketEvents.getAPI().load();
            PacketEvents.getAPI().init();
            available = true;
        } catch (Throwable error) {
            available = false;
            Throwable root = error;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            plugin.getLogger().warning("PacketEvents could not be initialised; skin refresh will rely on "
                    + "the Paper API only: " + error + " (root cause: " + root + ")");
        }
    }

    public void shutdown() {
        pending.clear();
        unregisterListener();
        if (available) {
            try {
                PacketEvents.getAPI().terminate();
            } catch (Throwable ignored) {
                // shutting down anyway
            }
            available = false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isListenerRegistered() {
        return listenerRegistered;
    }

    public int pendingCount() {
        return pending.size();
    }

    /** Call before mutating the profile so the resulting packet can be observed. */
    public void beginTracking(UUID player) {
        if (!available) {
            return;
        }
        pending.add(player);
        ensureListener();
    }

    /**
     * After the profile mutation: if no {@code PLAYER_INFO_UPDATE} mentioning the
     * player was observed within {@code verifyTicks}, run a corrective refresh.
     */
    public void verifyAfter(Player player, SkinTexture texture, int verifyTicks) {
        if (!available) {
            return;
        }
        scheduler.entityDelayed(player, () -> {
            boolean unobserved = pending.remove(player.getUniqueId());
            if (unobserved && player.isOnline()) {
                correctiveRefresh(player, texture);
            }
            if (pending.isEmpty()) {
                unregisterListener();
            }
        }, verifyTicks);
    }

    /** Unconditional corrective refresh (used when refresh mode is {@code packets}). */
    public void refresh(Player player, SkinTexture texture) {
        correctiveRefresh(player, texture);
    }

    private void correctiveRefresh(Player player, SkinTexture texture) {
        if (!player.isOnline()) {
            return;
        }
        PlayerProfile profile = player.getPlayerProfile();
        profile.removeProperty("textures");
        profile.setProperty(new ProfileProperty("textures", texture.value(), texture.signature()));
        player.setPlayerProfile(profile);
        // Folia: hide/show touches the *viewer's* entity state, so each viewer's
        // share runs on that viewer's entity scheduler — never cross-region.
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(player)) {
                continue;
            }
            scheduler.entity(viewer, () -> {
                if (!viewer.isOnline() || !player.isOnline()) {
                    return;
                }
                viewer.hidePlayer(plugin, player);
                viewer.showPlayer(plugin, player);
            });
        }
        player.sendHealthUpdate();
    }

    private void ensureListener() {
        if (listenerRegistered || !available) {
            return;
        }
        PacketEvents.getAPI().getEventManager().registerListener(listener);
        listenerRegistered = true;
    }

    private void unregisterListener() {
        if (!listenerRegistered || !available) {
            return;
        }
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(listener);
        } catch (Throwable ignored) {
            // API already terminated
        }
        listenerRegistered = false;
    }

    private final class RefreshListener extends PacketListenerAbstract {

        private RefreshListener() {
            super(PacketListenerPriority.MONITOR);
        }

        @Override
        public void onPacketSend(PacketSendEvent event) {
            if (pending.isEmpty()) {
                return;
            }
            PacketTypeCommon type = event.getPacketType();
            if (type != PacketType.Play.Server.PLAYER_INFO_UPDATE) {
                return;
            }
            WrapperPlayServerPlayerInfoUpdate wrapper = new WrapperPlayServerPlayerInfoUpdate(event);
            for (WrapperPlayServerPlayerInfoUpdate.PlayerInfo info : wrapper.getEntries()) {
                UUID id = info.getProfileId();
                if (id != null) {
                    pending.remove(id);
                }
            }
        }
    }
}
