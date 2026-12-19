package cv.yuhatine.skins.common.skin;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinModel;
import cv.yuhatine.skins.api.SkinTexture;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TexturePropertyParserTest {

    static String encode(String json) {
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    static String textureJson(String skinUrl, String model) {
        String metadata = model == null ? "" : ",\"metadata\":{\"model\":\"" + model + "\"}";
        return "{\"timestamp\":1700000000000,\"profileId\":\"069a79f444e94726a5befca90e38aaf5\","
                + "\"profileName\":\"Notch\",\"textures\":{\"SKIN\":{\"url\":\"" + skinUrl + "\"" + metadata + "}}}";
    }

    @Test
    void parsesOfficialSignedTexture() throws Exception {
        String value = encode(textureJson("http://textures.minecraft.net/texture/abc123def", "slim"));
        SkinTexture texture = TexturePropertyParser.toSkinTexture(value, "c2lnbmF0dXJl");
        assertThat(texture.value()).isEqualTo(value);
        assertThat(texture.signature()).isEqualTo("c2lnbmF0dXJl");
        assertThat(texture.model()).isEqualTo(SkinModel.SLIM);
        assertThat(texture.textureUrl()).isEqualTo("https://textures.minecraft.net/texture/abc123def");
        assertThat(texture.textureHash()).hasSize(64);
        assertThat(texture.isSigned()).isTrue();
        assertThat(texture.shortHash()).hasSize(8);
    }

    @Test
    void classicIsDefault() throws Exception {
        String value = encode(textureJson("https://textures.minecraft.net/texture/abc", null));
        SkinTexture texture = TexturePropertyParser.toSkinTexture(value, "sig");
        assertThat(texture.model()).isEqualTo(SkinModel.CLASSIC);
    }

    @Test
    void hashChangesWithSignature() throws Exception {
        String value = encode(textureJson("https://textures.minecraft.net/texture/abc", null));
        SkinTexture a = TexturePropertyParser.toSkinTexture(value, "sig-a");
        SkinTexture b = TexturePropertyParser.toSkinTexture(value, "sig-b");
        SkinTexture again = TexturePropertyParser.toSkinTexture(value, "sig-a");
        assertThat(a.textureHash()).isNotEqualTo(b.textureHash());
        assertThat(a.textureHash()).isEqualTo(again.textureHash());
    }

    @Test
    void rejectsMalformedOrHostilePayloads() {
        assertInvalid(null, "sig");
        assertInvalid("", "sig");
        assertInvalid("!!!not-base64!!!", "sig");
        assertInvalid(encode("not json"), "sig");
        assertInvalid(encode("{\"textures\":{}}"), "sig");
        assertInvalid(encode(textureJson("https://evil.example/texture/abc", null)), "sig");
        assertInvalid(encode(textureJson("http://127.0.0.1/texture/abc", null)), "sig");
        assertInvalid(encode(textureJson("javascript:alert(1)", null)), "sig");
        assertInvalid("A".repeat(TexturePropertyParser.MAX_VALUE_LENGTH + 1), "sig");
        assertInvalid(encode(textureJson("https://textures.minecraft.net/texture/abc", null)), "S".repeat(3000));
    }

    @Test
    void extraHostsAllowedOnlyWhenConfigured() throws Exception {
        String value = encode(textureJson("https://cdn.example.org/skins/abc.png", null));
        assertThatThrownBy(() -> TexturePropertyParser.toSkinTexture(value, "sig"))
                .isInstanceOf(SkinApiException.class);
        SkinTexture texture = TexturePropertyParser.toSkinTexture(value, "sig", Set.of("cdn.example.org"));
        assertThat(texture.textureUrl()).isEqualTo("https://cdn.example.org/skins/abc.png");
    }

    private static void assertInvalid(String value, String signature) {
        assertThatThrownBy(() -> TexturePropertyParser.toSkinTexture(value, signature))
                .isInstanceOf(SkinApiException.class)
                .extracting(e -> ((SkinApiException) e).reason())
                .isEqualTo(SkinApiException.Reason.INVALID_TEXTURE);
    }
}
