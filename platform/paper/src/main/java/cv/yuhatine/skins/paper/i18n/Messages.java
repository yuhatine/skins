package cv.yuhatine.skins.paper.i18n;

import cv.yuhatine.skins.common.config.YamlConfig;
import cv.yuhatine.skins.common.text.TextRenderer;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Localized message bundle.
 *
 * <p>Messages live in {@code plugins/YuhaSkins/i18n/<lang>.yml} with a MiniMessage /
 * legacy / hex format. English ({@code en_US}) is the fallback: missing keys are
 * resolved from the bundled English resource, and unknown keys render as the key
 * itself (never as a crash or an empty string).</p>
 */
public final class Messages {

    private static final String FALLBACK_LANGUAGE = "en_US";

    private final Plugin plugin;
    private final YamlConfig primary;
    private final YamlConfig fallback;
    private final Component prefix;
    private final String language;

    private Messages(Plugin plugin, YamlConfig primary, YamlConfig fallback, String language) {
        this.plugin = plugin;
        this.primary = primary;
        this.fallback = fallback;
        this.language = language;
        this.prefix = TextRenderer.render(primary.getString("prefix",
                fallback.getString("prefix", "[<aqua>YuhaSkins</aqua>]")));
    }

    public static Messages load(Plugin plugin, Path dataFolder, String language) {
        String requested = language == null || language.isBlank() ? FALLBACK_LANGUAGE : language;
        Path dir = dataFolder.resolve("i18n");
        Path languageFile = dir.resolve(requested + ".yml");

        YamlConfig fallback = loadResource(plugin, "i18n/" + FALLBACK_LANGUAGE + ".yml");
        if (!requested.equals(FALLBACK_LANGUAGE) && !Files.exists(languageFile)) {
            copyResourceIfPresent(plugin, "i18n/" + requested + ".yml", languageFile);
        }
        YamlConfig primary = Files.exists(languageFile)
                ? YamlConfig.load(languageFile) : fallback;
        if (primary.isEmpty()) {
            primary = fallback;
            requested = FALLBACK_LANGUAGE;
        }
        return new Messages(plugin, primary, fallback, requested);
    }

    private static YamlConfig loadResource(Plugin plugin, String resource) {
        try (InputStream stream = plugin.getResource(resource)) {
            if (stream == null) {
                return YamlConfig.empty();
            }
            return YamlConfig.load(stream);
        } catch (IOException error) {
            return YamlConfig.empty();
        }
    }

    private static void copyResourceIfPresent(Plugin plugin, String resource, Path target) {
        try (InputStream stream = plugin.getResource(resource)) {
            if (stream == null) {
                return;
            }
            Files.createDirectories(target.getParent());
            Files.copy(stream, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            plugin.getLogger().warning("Could not write " + target.getFileName() + ": " + error.getMessage());
        }
    }

    public Component prefix() {
        return prefix;
    }

    public String language() {
        return language;
    }

    /** Resolves a message key with {@code {placeholder}} arguments. */
    public String raw(String key, Map<String, String> args) {
        String value = primary.getString("messages." + key, null);
        if (value == null || value.isBlank()) {
            value = fallback.getString("messages." + key, key);
        }
        if (args != null && !args.isEmpty()) {
            StringBuilder rebuilt = new StringBuilder(value);
            for (Map.Entry<String, String> entry : args.entrySet()) {
                replaceAll(rebuilt, "{" + entry.getKey() + "}",
                        entry.getValue() == null ? "" : entry.getValue());
            }
            value = rebuilt.toString();
        }
        return value;
    }

    private static void replaceAll(StringBuilder text, String token, String replacement) {
        int index = text.indexOf(token);
        while (index >= 0) {
            text.replace(index, index + token.length(), replacement);
            index = text.indexOf(token, index + replacement.length());
        }
    }

    /** Renders a message (prefix + text) as a component. */
    public Component format(String key, Map<String, String> args) {
        return prefix.append(TextRenderer.render(raw(key, args)));
    }

    public void send(CommandSender to, String key, Map<String, String> args) {
        to.sendMessage(format(key, args));
    }

    public void send(CommandSender to, String key) {
        send(to, key, Map.of());
    }

    /** Renders a configuration string (GUI title, lore line, ...) without a prefix. */
    public Component config(String raw) {
        return TextRenderer.render(raw);
    }

    public static Map<String, String> args(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
