package cv.yuhatine.skins.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import cv.yuhatine.skins.storage.JdbcSkinRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * YuhaSkins Velocity module.
 *
 * <p>Responsibilities on the proxy:</p>
 * <ol>
 *   <li>Read the shared database and inject the stored skin into the joining
 *       player's {@code GameProfile} (so backends and the proxy tab list are
 *       consistent from the first join);</li>
 *   <li>relay {@code yuhaskins:sync} messages between backend servers;</li>
 *   <li>expose a small {@code /yuhaskins} status/reload command.</li>
 * </ol>
 *
 * <p>The shared database is the single source of truth; this module never writes
 * selections and never performs external HTTP requests.</p>
 */
@Plugin(id = "yuhaskins", name = "YuhaSkins", version = "1.0.0",
        description = "YuhaSkins proxy module: shared-database login skins and cross-server sync relay.",
        authors = {"OC", "Yuhatine"}, url = "https://github.com/yuhatine/skins")
public final class YuhaSkinsVelocityPlugin {

    private final ProxyServer server;
    private final Path dataDirectory;
    private final Logger logger;

    private VelocityConfig config;
    private JdbcSkinRepository repository;
    private LoginSkinListener loginListener;
    private SyncRelay syncRelay;

    @Inject
    public YuhaSkinsVelocityPlugin(ProxyServer server, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.dataDirectory = dataDirectory;
        this.logger = LoggerFactory.getLogger("YuhaSkins");
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        config = VelocityConfig.load(dataDirectory);

        repository = new JdbcSkinRepository(config.databaseSettings(), logger::info);
        repository.init().whenComplete((ignored, error) -> {
            if (error != null || !repository.isAvailable()) {
                logger.warn("Storage is unavailable on the proxy; login skins are disabled (see above)");
            } else {
                logger.info("YuhaSkins Velocity: storage ready ({}), login skins {}",
                        config.databaseSettings().type().id(),
                        config.applyOnLogin() ? "enabled" : "disabled");
            }
        });

        if (config.applyOnLogin()) {
            loginListener = new LoginSkinListener(config, repository, logger);
            server.getEventManager().register(this, loginListener);
        }
        if (config.syncRelayEnabled()) {
            syncRelay = new SyncRelay(server);
            server.getEventManager().register(this, syncRelay);
        }
        new VelocityCommand(this).register(server);
        logger.info("YuhaSkins Velocity {} enabled", "1.0.0");
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        if (syncRelay != null) {
            syncRelay.shutdown();
        }
        if (repository != null) {
            repository.close();
        }
        logger.info("YuhaSkins Velocity disabled");
    }

    public ProxyServer server() {
        return server;
    }

    public JdbcSkinRepository repository() {
        return repository;
    }

    public VelocityConfig config() {
        return config;
    }

    public Logger logger() {
        return logger;
    }

    /** Reloads the proxy configuration (storage is kept). */
    public void reload() {
        VelocityConfig reloaded = VelocityConfig.load(dataDirectory);
        this.config = reloaded;
        logger.info("YuhaSkins Velocity configuration reloaded");
    }
}
