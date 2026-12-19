package cv.yuhatine.skins.paper.input;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Paper Dialog API input provider (Paper 1.21.7+ / 26.x).
 *
 * <p>This class must only be loaded after {@link DialogSupport#isAvailable()} returned true:
 * its bytecode references {@code io.papermc.paper.dialog.*} types that do not exist
 * on 1.21.0–1.21.6, so it is never touched on those servers.</p>
 */
final class DialogInputProvider {

    static final Key INPUT_KEY = Key.key("yuhaskins", "input");
    static final Key CANCEL_KEY = Key.key("yuhaskins", "input_cancel");

    private DialogInputProvider() {
    }

    static void show(Player player, Component title, Component label, Component confirmLabel,
                     Component cancelLabel, int maxLength) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(title)
                        .canCloseWithEscape(true)
                        .pause(false)
                        .inputs(List.of(DialogInput.text("input", label)
                                .initial("")
                                .maxLength(Math.max(1, maxLength))
                                .width(320)
                                .labelVisible(true)
                                .build()))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(confirmLabel)
                                .width(120)
                                .action(DialogAction.customClick(INPUT_KEY, BinaryTagHolder.binaryTagHolder("{}")))
                                .build(),
                        ActionButton.builder(cancelLabel)
                                .width(120)
                                .action(DialogAction.customClick(CANCEL_KEY, BinaryTagHolder.binaryTagHolder("{}")))
                                .build())));
        player.showDialog(dialog);
    }
}
