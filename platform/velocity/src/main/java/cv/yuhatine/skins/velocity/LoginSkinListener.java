package cv.yuhatine.skins.velocity;

import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.GameProfileRequestEvent;
import com.velocitypowered.api.util.GameProfile;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.storage.JdbcSkinRepository;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Injects the stored YuhaSkins selection into the joining player's GameProfile.
 *
 * <p>Runs as an async {@link EventTask}: the database lookup never blocks the proxy
 * event thread, and the event is completed immediately when the lookup times out
 * (the backend join-time sync still applies the skin).</p>
 */
public final class LoginSkinListener {

    private final VelocityConfig config;
    private final JdbcSkinRepository repository;
    private final Logger logger;

    public LoginSkinListener(VelocityConfig config, JdbcSkinRepository repository, Logger logger) {
        this.config = config;
        this.repository = repository;
        this.logger = logger;
    }

    @Subscribe
    public EventTask onGameProfileRequest(GameProfileRequestEvent event) {
        if (!config.applyOnLogin()) {
            return null; // not awaited: continue with the vanilla profile
        }
        UUID uuid = event.getGameProfile().getId();
        if (uuid == null) {
            return null; // not awaited: continue with the vanilla profile
        }
        return EventTask.async(() -> {
            try {
                Optional<SkinSelection> selection = repository.findSelection(uuid)
                        .get(config.loginTimeoutMillis(), TimeUnit.MILLISECONDS);
                if (selection.isEmpty()) {
                    return;
                }
                SkinTexture texture = selection.get().texture();
                List<GameProfile.Property> properties = new ArrayList<>();
                for (GameProfile.Property property : event.getGameProfile().getProperties()) {
                    if (!"textures".equals(property.getName())) {
                        properties.add(property);
                    }
                }
                properties.add(new GameProfile.Property("textures", texture.value(), texture.signature()));
                event.setGameProfile(event.getGameProfile().withProperties(properties));
                logger.info("Applied YuhaSkins selection (revision {}) to {}",
                        selection.get().revision(), event.getUsername());
            } catch (Exception error) {
                // Never break login: the backend join-sync still applies the selection.
                logger.debug("Login skin lookup failed for {} ({}); join-sync will apply it",
                        event.getUsername(), error.toString());
            }
        });
    }
}
