package cv.yuhatine.skins.paper.sync;

import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

/**
 * Plugin-message channel {@code yuhaskins:sync} used to propagate selection
 * revisions across a Velocity network as an <b>optimisation</b>. The shared
 * database remains the source of truth: if no message ever arrives (no Velocity
 * module, proxy restart, packet loss), the join-time sync still applies the latest
 * selection.
 *
 * <p>Payload (v1): {@code byte version, long revision, UTF uuid}.</p>
 *
 * <p>Incoming messages are only trusted when the payload UUID equals the sending
 * player's UUID and the revision is newer than what this session has applied.
 * A client can therefore at most trigger a redundant database read of its own
 * selection, never affect another player.</p>
 */
public final class SyncChannel implements PluginMessageListener {

    public static final String CHANNEL = "yuhaskins:sync";
    private static final byte VERSION = 1;

    private final Plugin plugin;
    private final SkinService service;
    private final PaperScheduler scheduler;

    public SyncChannel(Plugin plugin, SkinService service, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.service = service;
        this.scheduler = scheduler;
    }

    public void register() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, this);
    }

    public void unregister() {
        try {
            plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, CHANNEL);
            plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL, this);
        } catch (Throwable ignored) {
            // already unregistered (plugin disabling)
        }
    }

    /** Sends the new revision to the player's current server (proxy) connection. */
    public void publish(Player player, long revision) {
        if (player == null || !player.isOnline()) {
            return;
        }
        byte[] payload;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeByte(VERSION);
                out.writeLong(revision);
                out.writeUTF(player.getUniqueId().toString());
            }
            payload = bytes.toByteArray();
        } catch (IOException error) {
            return;
        }
        // Folia safety: packet sends must happen on the player's entity scheduler,
        // never from an async completion thread.
        scheduler.entity(player, () -> {
            if (player.isOnline()) {
                player.sendPluginMessage(plugin, CHANNEL, payload);
            }
        });
    }

    /** Handles a relayed revision message from the proxy (Velocity module). */
    @Override
    public void onPluginMessageReceived(String channel, Player sender, byte[] payload) {
        if (!CHANNEL.equals(channel) || payload == null || payload.length < 11) {
            return;
        }
        final UUID target;
        final long revision;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            byte version = in.readByte();
            if (version != VERSION) {
                return;
            }
            revision = in.readLong();
            target = UUID.fromString(in.readUTF());
        } catch (Exception error) {
            return;
        }
        if (!target.equals(sender.getUniqueId())) {
            return; // only the sender's own selection may be refreshed via a message
        }
        var applied = service.appliedRevision(target);
        if (applied.isPresent() && applied.get() >= revision) {
            return; // already applied on this server: nothing to do
        }
        scheduler.async(() -> service.syncOnJoin(target).whenComplete((result, error) -> {
            if (error == null && result == SkinApplyResult.APPLIED) {
                plugin.getLogger().fine("Applied relayed skin update for " + target);
            }
        }));
    }
}
