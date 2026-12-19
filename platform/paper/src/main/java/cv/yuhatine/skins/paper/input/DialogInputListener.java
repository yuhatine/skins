package cv.yuhatine.skins.paper.input;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.function.Consumer;

/**
 * Receives Dialog API responses. Registered only on servers where the Dialog API
 * exists (see {@link DialogInputProvider#isAvailable()}).
 */
final class DialogInputListener implements Listener {

    private final InputService inputService;

    DialogInputListener(InputService inputService) {
        this.inputService = inputService;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (!DialogInputProvider.INPUT_KEY.equals(event.getIdentifier())
                && !DialogInputProvider.CANCEL_KEY.equals(event.getIdentifier())) {
            return;
        }
        Player player = resolvePlayer(event);
        if (player == null) {
            return;
        }
        Consumer<String> callback = inputService.takeDialogCallback(player.getUniqueId());
        if (callback == null) {
            return;
        }
        if (DialogInputProvider.CANCEL_KEY.equals(event.getIdentifier())) {
            return; // cancelled: callback dropped
        }
        String text = event.getDialogResponseView() == null ? null
                : event.getDialogResponseView().getText("input");
        callback.accept(text == null ? "" : text);
    }

    private static Player resolvePlayer(PlayerCustomClickEvent event) {
        if (event.getCommonConnection() instanceof PlayerGameConnection connection) {
            return connection.getPlayer();
        }
        return null;
    }
}
