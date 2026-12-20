package cv.yuhatine.skins.velocity;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * {@code /yuhaskins status | reload} on the proxy.
 * Permissions: {@code yuhaskins.use} (status), {@code yuhaskins.admin.reload} (reload).
 */
public final class VelocityCommand implements SimpleCommand {

    private static final Component PREFIX =
            Component.text("[", NamedTextColor.GRAY)
                    .append(Component.text("YuhaSkins", NamedTextColor.AQUA))
                    .append(Component.text("] ", NamedTextColor.GRAY));

    private final YuhaSkinsVelocityPlugin plugin;

    public VelocityCommand(YuhaSkinsVelocityPlugin plugin) {
        this.plugin = plugin;
    }

    /** Registers the command with the proxy (called from ProxyInitializeEvent). */
    public void register(ProxyServer server) {
        server.getCommandManager().register(
                server.getCommandManager().metaBuilder("yuhaskins").aliases("ysv").build(), this);
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        String[] args = invocation.arguments();
        if (!source.hasPermission("yuhaskins.use")) {
            source.sendMessage(PREFIX.append(Component.text("You do not have permission.", NamedTextColor.RED)));
            return;
        }
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            if (plugin.repository() == null) {
                source.sendMessage(PREFIX.append(Component.text("Storage not initialised.", NamedTextColor.RED)));
                return;
            }
            plugin.repository().status().thenAccept(status -> source.sendMessage(PREFIX
                    .append(Component.text("Proxy module | storage ", NamedTextColor.GRAY))
                    .append(Component.text(status.backend(), NamedTextColor.WHITE))
                    .append(Component.text(" | available: ", NamedTextColor.GRAY))
                    .append(Component.text(String.valueOf(status.available()),
                            status.available() ? NamedTextColor.GREEN : NamedTextColor.RED))
                    .append(Component.text(" | schema: " + status.schemaVersion() + " | latency: "
                            + status.latencyMs() + "ms", NamedTextColor.GRAY))));
            return;
        }
        if ("reload".equalsIgnoreCase(args[0])) {
            if (!source.hasPermission("yuhaskins.admin.reload")) {
                source.sendMessage(PREFIX.append(Component.text("You do not have permission.", NamedTextColor.RED)));
                return;
            }
            plugin.reload();
            source.sendMessage(PREFIX.append(Component.text("Configuration reloaded.", NamedTextColor.GREEN)));
            return;
        }
        source.sendMessage(PREFIX.append(Component.text("Usage: /yuhaskins [status|reload]", NamedTextColor.GRAY)));
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return invocation.source().hasPermission("yuhaskins.use");
    }
}
