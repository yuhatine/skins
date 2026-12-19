package cv.yuhatine.skins.paper.listener;

import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.paper.sync.SyncChannel;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Player lifecycle: join-time skin sync (revision-based, never blocking the join)
 * and cache cleanup on disconnect.
 */
public final class PlayerListener implements Listener {

    private final Plugin plugin;
    private final SkinService service;
    private final SyncChannel syncChannel;

    public PlayerListener(Plugin plugin, SkinService service, SyncChannel syncChannel) {
        this.plugin = plugin;
        this.service = service;
        this.syncChannel = syncChannel;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        service.syncOnJoin(player.getUniqueId())
                .thenCompose(result -> result == SkinApplyResult.APPLIED
                        ? service.selectedSkin(player.getUniqueId())
                        : CompletableFuture.completedFuture(Optional.<SkinSelection>empty()))
                .thenAccept(selection -> selection.ifPresent(value -> syncChannel.publish(player, value.revision())))
                .exceptionally(error -> {
                    plugin.getLogger().fine("Join sync for " + player.getName() + " failed: " + error.getMessage());
                    return null;
                });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        service.forgetPlayer(event.getPlayer().getUniqueId());
    }
}
