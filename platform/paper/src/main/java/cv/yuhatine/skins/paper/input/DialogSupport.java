package cv.yuhatine.skins.paper.input;

/**
 * Dialog API capability probe.
 *
 * <p>This class intentionally references <b>no</b> {@code io.papermc.paper.*} types:
 * probing through Class.forName strings keeps the JVM from linking any Dialog class
 * on servers that do not ship the API (Paper 1.21.0–1.21.6), where verifying a class
 * that mentions Dialog types would throw {@code NoClassDefFoundError} at the call
 * site.</p>
 */
final class DialogSupport {

    private static final String[] REQUIRED_CLASSES = {
            "io.papermc.paper.dialog.Dialog",
            "io.papermc.paper.dialog.DialogResponseView",
            "io.papermc.paper.event.player.PlayerCustomClickEvent",
            "io.papermc.paper.registry.data.dialog.DialogBase",
            "io.papermc.paper.registry.data.dialog.DialogRegistryEntry$Builder",
            "io.papermc.paper.registry.data.dialog.ActionButton",
            "io.papermc.paper.registry.data.dialog.type.DialogType",
            "io.papermc.paper.registry.data.dialog.action.DialogAction",
            "io.papermc.paper.registry.data.dialog.input.DialogInput",
            "io.papermc.paper.connection.PlayerGameConnection"
    };

    private DialogSupport() {
    }

    static boolean isAvailable() {
        try {
            ClassLoader loader = DialogSupport.class.getClassLoader();
            for (String className : REQUIRED_CLASSES) {
                Class.forName(className, false, loader);
            }
            return true;
        } catch (Throwable missing) {
            return false;
        }
    }
}
