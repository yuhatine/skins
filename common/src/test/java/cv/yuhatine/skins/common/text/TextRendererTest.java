package cv.yuhatine.skins.common.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextRendererTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static java.util.Set<net.kyori.adventure.text.format.NamedTextColor> colors(Component component) {
        java.util.Set<net.kyori.adventure.text.format.NamedTextColor> colors = new java.util.LinkedHashSet<>();
        collectColors(component, colors);
        return colors;
    }

    private static void collectColors(Component component, java.util.Set<net.kyori.adventure.text.format.NamedTextColor> out) {
        if (component.color() instanceof net.kyori.adventure.text.format.NamedTextColor named) {
            out.add(named);
        }
        component.children().forEach(child -> collectColors(child, out));
    }

    private static String plain(String raw) {
        return plain(TextRenderer.render(raw));
    }

    @Test
    void rendersMiniMessage() {
        Component component = TextRenderer.render("<green>Done</green>");
        assertThat(plain(component)).isEqualTo("Done");
        assertThat(colors(component)).contains(net.kyori.adventure.text.format.NamedTextColor.GREEN);
    }

    @Test
    void rendersGradientMiniMessage() {
        Component component = TextRenderer.render("<gradient:#00FFFF:#0000FF>Change Skin</gradient>");
        assertThat(plain(component)).isEqualTo("Change Skin");
    }

    @Test
    void rendersLegacyAmpersandCodes() {
        Component component = TextRenderer.render("&bChange Skin");
        assertThat(plain(component)).isEqualTo("Change Skin");
    }

    @Test
    void rendersLegacySectionCodes() {
        Component component = TextRenderer.render("§aAccepted");
        assertThat(plain(component)).isEqualTo("Accepted");
    }

    @Test
    void rendersAmpersandHexColors() {
        Component component = TextRenderer.render("&#FF00FFColored");
        assertThat(plain(component)).isEqualTo("Colored");
    }

    @Test
    void rendersSectionHexAndBungeeCordHex() {
        assertThat(plain(TextRenderer.render("§x§f§f§0§0§f§fColored"))).isEqualTo("Colored");
    }

    @Test
    void mixedLegacyInsideMiniMessageIsHandled() {
        // "&a" inside a MiniMessage context must not leak as literal text.
        assertThat(plain(TextRenderer.render("<#00FFFF>Hi &aThere"))).contains("Hi");
        assertThat(plain(TextRenderer.render("<#00FFFF>Hi &aThere"))).doesNotContain("&a");
    }

    @Test
    void literalAngleBracketsSurviveParsing() {
        assertThat(plain(TextRenderer.render("Reach <3 this"))).isEqualTo("Reach <3 this");
        assertThat(plain(TextRenderer.render("a <b c"))).isEqualTo("a <b c");
        assertThat(plain(TextRenderer.render("player <name> here"))).contains("<name>");
    }

    @Test
    void smallcapsOnlyWhenRequested() {
        assertThat(plain(TextRenderer.render("<smallcaps>hello world</smallcaps>")))
                .isEqualTo("ʜᴇʟʟᴏ ᴡᴏʀʟᴅ");
        assertThat(plain(TextRenderer.render("hello world"))).isEqualTo("hello world");
        assertThat(plain(TextRenderer.render("<gray>[<aqua>YuhaSkins</aqua>]</gray>")))
                .isEqualTo("[YuhaSkins]");
    }

    @Test
    void placeholdersAreResolvedBeforeParsing() {
        Component component = TextRenderer.render("&a%yuhaskins_saved_skins% skins",
                raw -> raw.replace("%yuhaskins_saved_skins%", "5"));
        assertThat(plain(component)).isEqualTo("5 skins");
    }

    @Test
    void emptyAndNullAreSafe() {
        assertThat(plain(TextRenderer.render(null))).isEmpty();
        assertThat(plain(TextRenderer.render(""))).isEmpty();
        assertThat(TextRenderer.literal("x").color()).isNull();
    }
}
