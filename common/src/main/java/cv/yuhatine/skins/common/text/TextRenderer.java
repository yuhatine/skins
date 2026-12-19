package cv.yuhatine.skins.common.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders configuration/message strings that may be written in any of the
 * supported formats: MiniMessage, legacy {@code §} codes, legacy {@code &} codes
 * and {@code &#RRGGBB} hex.
 *
 * <p>Order of operations (each step is documented so that literal text is never
 * swallowed by a parser):</p>
 * <ol>
 *   <li>placeholder resolution (a function supplied by the caller; when PAPI is
 *       present the platform supplies {@code %yuhaskins_...%} expansion);</li>
 *   <li>legacy hex normalization: {@code &#RRGGBB} and {@code §x§r§r§g§g§b§b} become
 *       {@code <#RRGGBB>};</li>
 *   <li>{@code <smallcaps>...} is transformed into Unicode small caps (only when
 *       explicitly present — the plugin prefix is never transformed);</li>
 *   <li>if a recognized MiniMessage tag remains, the string is parsed with
 *       MiniMessage (its parser is lenient and never throws on invalid tags);</li>
 *   <li>otherwise legacy {@code &} / {@code §} codes are parsed with a legacy
 *       serializer that supports hex colors;</li>
 *   <li>otherwise the string is plain text.</li>
 * </ol>
 *
 * <p>Literal {@code <} characters that are not valid MiniMessage tags are escaped
 * with {@code \<} so that user- or config-supplied text is preserved verbatim.</p>
 */
public final class TextRenderer {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY_AMPERSAND =
            LegacyComponentSerializer.builder().character('&').hexColors().hexCharacter('#').build();
    private static final LegacyComponentSerializer LEGACY_SECTION =
            LegacyComponentSerializer.builder().character('§').hexColors().build();

    /** Legacy hex, e.g. {@code &#00FFFF}. */
    private static final Pattern LEGACY_HEX = Pattern.compile("(?<!\\\\)&#([0-9A-Fa-f]{6})");
    /** BungeeCord hex, e.g. {@code §x§a§2§5§9§8§1}. */
    private static final Pattern BUNGEE_HEX = Pattern.compile("(?<!\\\\)(?:§x)?(?:§[0-9A-Fa-f]){6}");

    /** A MiniMessage-like tag (named or hex color) that may legitimately appear in configuration strings. */
    private static final Pattern VALID_TAG =
            Pattern.compile("</?([a-zA-Z][a-zA-Z0-9_]*|#[0-9a-fA-F]{6,8})(?::[^<>]*)?/?>");
    private static final Pattern KNOWN_TAG_NAMES = Pattern.compile(
            "^(color|colour|c|gradient|transition|rainbow|bold|b|italic|i|em|underlined|u|"
                    + "strikethrough|st|obfuscated|obf|reset|shadow|click|hover|insert|font|newline|br|"
                    + "selector|score|nbt|lang|smallcaps|small|pridelike|key|player|"
                    + "black|dark_blue|dark_green|dark_aqua|dark_red|dark_purple|gold|gray|dark_gray|"
                    + "blue|green|aqua|red|light_purple|yellow|white)$");

    /** Legacy {@code &}/{@code §} color and format codes -> MiniMessage tags. */
    private static final java.util.Map<Character, String> LEGACY_TO_MINI = java.util.Map.ofEntries(
            java.util.Map.entry('0', "black"), java.util.Map.entry('1', "dark_blue"),
            java.util.Map.entry('2', "dark_green"), java.util.Map.entry('3', "dark_aqua"),
            java.util.Map.entry('4', "dark_red"), java.util.Map.entry('5', "dark_purple"),
            java.util.Map.entry('6', "gold"), java.util.Map.entry('7', "gray"),
            java.util.Map.entry('8', "dark_gray"), java.util.Map.entry('9', "blue"),
            java.util.Map.entry('a', "green"), java.util.Map.entry('b', "aqua"),
            java.util.Map.entry('c', "red"), java.util.Map.entry('d', "light_purple"),
            java.util.Map.entry('e', "yellow"), java.util.Map.entry('f', "white"),
            java.util.Map.entry('k', "obfuscated"), java.util.Map.entry('l', "bold"),
            java.util.Map.entry('m', "strikethrough"), java.util.Map.entry('n', "underlined"),
            java.util.Map.entry('o', "italic"), java.util.Map.entry('r', "reset"));

    private static final Pattern LEGACY_CODE = Pattern.compile("(?<!\\\\)[&§]([0-9a-fk-orA-FK-OR])");

    private static final Pattern SMALLCAPS = Pattern.compile(
            "<smallcaps>(.*?)</smallcaps>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Map<Character, Character> SMALLCAPS_MAP = Map.ofEntries(
            Map.entry('a', 'ᴀ'), Map.entry('b', 'ʙ'), Map.entry('c', 'ᴄ'), Map.entry('d', 'ᴅ'),
            Map.entry('e', 'ᴇ'), Map.entry('f', 'ꜰ'), Map.entry('g', 'ɢ'), Map.entry('h', 'ʜ'),
            Map.entry('i', 'ɪ'), Map.entry('j', 'ᴊ'), Map.entry('k', 'ᴋ'), Map.entry('l', 'ʟ'),
            Map.entry('m', 'ᴍ'), Map.entry('n', 'ɴ'), Map.entry('o', 'ᴏ'), Map.entry('p', 'ᴘ'),
            Map.entry('q', 'ǫ'), Map.entry('r', 'ʀ'), Map.entry('s', 'ꜱ'), Map.entry('t', 'ᴛ'),
            Map.entry('u', 'ᴜ'), Map.entry('v', 'ᴠ'), Map.entry('w', 'ᴡ'), Map.entry('y', 'ʏ'),
            Map.entry('z', 'ᴢ'));

    private TextRenderer() {
    }

    /** Renders a raw string with no placeholders. */
    public static Component render(String raw) {
        return render(raw, Function.identity());
    }

    /** Renders a raw string, resolving {@code %placeholder%} entries first. */
    public static Component render(String raw, Function<String, String> placeholderResolver) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        String text = placeholderResolver == null ? raw : placeholderResolver.apply(raw);
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }

        text = normalizeHex(text);
        text = legacyCodesToMini(text);
        text = text.replace("\\&", "&").replace("\\§", "§");
        text = applySmallcaps(text);

        if (containsKnownTag(text)) {
            try {
                return MINI.deserialize(escapeUnknownTags(text));
            } catch (RuntimeException ignored) {
                // Fall through to legacy / plain rendering below.
            }
        }
        if (text.indexOf('§') >= 0) {
            try {
                return LEGACY_SECTION.deserialize(text);
            } catch (RuntimeException ignored) {
                // fall through
            }
        }
        if (text.indexOf('&') >= 0) {
            try {
                return LEGACY_AMPERSAND.deserialize(text);
            } catch (RuntimeException ignored) {
                // fall through
            }
        }
        return Component.text(text);
    }

    /** Converts {@code &}/{@code §} legacy codes into MiniMessage tags. */
    static String legacyCodesToMini(String text) {
        Matcher matcher = LEGACY_CODE.matcher(text);
        StringBuilder rebuilt = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String tag = LEGACY_TO_MINI.get(Character.toLowerCase(matcher.group(1).charAt(0)));
            if (tag == null) {
                continue;
            }
            rebuilt.append(text, last, matcher.start());
            rebuilt.append('<').append(tag).append('>');
            last = matcher.end();
        }
        rebuilt.append(text.substring(last));
        return rebuilt.toString();
    }

    /** Renders a raw string as plain text (never parsed as markup). Safe for user input. */
    public static Component literal(String text) {
        return Component.text(text == null ? "" : text);
    }

    /**
     * Escapes user-supplied text so that it can be substituted into a formatted
     * template (GUI item name/lore) without being interpreted as MiniMessage,
     * legacy codes or hex colors. The rendered text is identical to the input.
     */
    public static String escapeLiteral(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\\", "\\\\")
                .replace("<", "\\<")
                .replace("&", "\\&")
                .replace("§", "\\§");
    }

    /** A neutral gray placeholder used while async data loads. */
    public static Component loading() {
        return Component.text("...", NamedTextColor.GRAY);
    }

    static String normalizeHex(String text) {
        String out = LEGACY_HEX.matcher(text).replaceAll("<#$1>");
        Matcher bungee = BUNGEE_HEX.matcher(out);
        StringBuilder rebuilt = new StringBuilder();
        int last = 0;
        while (bungee.find()) {
            rebuilt.append(out, last, bungee.start());
            rebuilt.append("<#").append(cleanBungee(bungee.group())).append('>');
            last = bungee.end();
        }
        rebuilt.append(out.substring(last));
        return rebuilt.toString();
    }

    private static String cleanBungee(String group) {
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < group.length(); i++) {
            char c = group.charAt(i);
            if (Character.isLetterOrDigit(c) && c != 'x' && c != 'X') {
                hex.append(c);
            }
        }
        return hex.toString();
    }

    private static String applySmallcaps(String text) {
        Matcher matcher = SMALLCAPS.matcher(text);
        StringBuilder rebuilt = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            rebuilt.append(text, last, matcher.start());
            rebuilt.append(toSmallCaps(matcher.group(1)));
            last = matcher.end();
        }
        rebuilt.append(text.substring(last));
        return rebuilt.toString();
    }

    static String toSmallCaps(String input) {
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            Character mapped = SMALLCAPS_MAP.get(Character.toLowerCase(c));
            if (mapped != null) {
                out.append(mapped);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static boolean isKnownTag(String name) {
        return name.startsWith("#") || KNOWN_TAG_NAMES.matcher(name).matches();
    }

    private static boolean containsKnownTag(String text) {
        Matcher matcher = VALID_TAG.matcher(text);
        while (matcher.find()) {
            if (isKnownTag(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Escapes every {@code <} that does not start a recognized MiniMessage tag so
     * that literal text (for example {@code <3} or {@code <player>}) survives
     * MiniMessage parsing verbatim.
     */
    static String escapeUnknownTags(String text) {
        Matcher matcher = VALID_TAG.matcher(text);
        StringBuilder rebuilt = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            appendEscaped(rebuilt, text.substring(last, matcher.start()));
            if (isKnownTag(matcher.group(1))) {
                rebuilt.append(matcher.group());
            } else {
                appendEscaped(rebuilt, matcher.group());
            }
            last = matcher.end();
        }
        appendEscaped(rebuilt, text.substring(last));
        return rebuilt.toString();
    }

    private static void appendEscaped(StringBuilder out, String segment) {
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '<') {
                out.append("\\<");
            } else {
                out.append(c);
            }
        }
    }
}
