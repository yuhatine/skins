package cv.yuhatine.skins.paper.skin;

import cv.yuhatine.skins.api.SkinChangeCause;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.skin.SkinApplyTarget;
import cv.yuhatine.skins.paper.config.ConfigManager;
import cv.yuhatine.skins.paper.packet.PacketEventsBridge;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Applies signed texture properties to online players using the Paper
 * {@code PlayerProfile} API (the same modern approach SkinsRestorer uses), plus an
 * optional PacketEvents-verified refresh for versions where the client does not
 * rebuild the player entity on its own.
 *
 * <p>All profile mutations happen on the player's entity scheduler (Folia-safe).</p>
 */
public final class PaperSkinApplier implements SkinApplyTarget {

    private final ConfigManager config;
    private final PacketEventsBridge packets;
    private final PaperScheduler scheduler;

    public PaperSkinApplier(ConfigManager config, PacketEventsBridge packets, PaperScheduler scheduler) {
        this.config = config;
        this.packets = packets;
        this.scheduler = scheduler;
    }

    @Override
    public void apply(UUID player, SkinTexture texture, long revision, SkinChangeCause cause) {
        Player target = Bukkit.getPlayer(player);
        if (target == null) {
            return;
        }
        scheduler.entity(target, () -> applyNow(target, texture));
    }

    @Override
    public void clear(UUID player) {
        // Clearing only removes the YuhaSkins selection; the platform's own skin
        // returns on the next join/refresh, so nothing needs to be pushed now.
    }

    /** Profile mutation + refresh. Must run on the player's entity thread. */
    public void applyNow(Player target, SkinTexture texture) {
        if (!target.isOnline()) {
            return;
        }
        String mode = config.refreshMode();
        if ("auto".equals(mode)) {
            // Track before mutating so the resulting PLAYER_INFO_UPDATE can be observed.
            packets.beginTracking(target.getUniqueId());
        }
        PlayerProfile profile = target.getPlayerProfile();
        profile.removeProperty("textures");
        profile.setProperty(new ProfileProperty("textures", texture.value(), texture.signature()));
        target.setPlayerProfile(profile);

        if ("none".equals(mode)) {
            return;
        }
        target.sendHealthUpdate();
        if ("packets".equals(mode)) {
            packets.refresh(target, texture);
        } else if ("auto".equals(mode)) {
            packets.verifyAfter(target, texture, config.refreshVerifyTicks());
        }
    }
}
