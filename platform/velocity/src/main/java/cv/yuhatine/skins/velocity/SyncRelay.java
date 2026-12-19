package cv.yuhatine.skins.velocity;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;

/**
 * Relays {@code yuhaskins:sync} payloads between backend servers.
 *
 * <p>The message is consumed on the proxy and re-sent to every backend except the
 * one it came from, so a skin change on one backend reaches the others in the same
 * session. The database remains the source of truth — losing a relay only delays
 * propagation until the player joins that backend again.</p>
 */
public final class SyncRelay {

    public static final MinecraftChannelIdentifier CHANNEL =
            MinecraftChannelIdentifier.from("yuhaskins:sync");

    private final ProxyServer server;

    public SyncRelay(ProxyServer server) {
        this.server = server;
        server.getChannelRegistrar().register(CHANNEL);
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getIdentifier())) {
            return;
        }
        if (!(event.getSource() instanceof ServerConnection source)) {
            // Messages from players are consumed (never forwarded anywhere).
            event.setResult(PluginMessageEvent.ForwardResult.handled());
            return;
        }
        event.setResult(PluginMessageEvent.ForwardResult.handled());

        byte[] data = event.getData();
        if (data == null || data.length < 11) {
            return;
        }
        java.util.Set<com.velocitypowered.api.proxy.server.RegisteredServer> relayed = new java.util.HashSet<>();
        for (com.velocitypowered.api.proxy.Player player : server.getAllPlayers()) {
            java.util.Optional<ServerConnection> connection = player.getCurrentServer();
            if (connection.isEmpty() || connection.get().equals(source)) {
                continue;
            }
            com.velocitypowered.api.proxy.server.RegisteredServer registered = connection.get().getServer();
            if (!relayed.add(registered)) {
                continue;
            }
            try {
                registered.sendPluginMessage(CHANNEL, data);
            } catch (Exception error) {
                // A backend that disappeared mid-relay is not an error worth logging.
            }
        }
    }

    public void shutdown() {
        try {
            server.getChannelRegistrar().unregister(CHANNEL);
        } catch (Throwable ignored) {
            // proxy shutting down
        }
    }
}
