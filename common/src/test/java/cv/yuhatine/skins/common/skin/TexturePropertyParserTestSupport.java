package cv.yuhatine.skins.common.skin;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Shared fixtures for service-level tests. */
final class TexturePropertyParserTestSupport {

    private TexturePropertyParserTestSupport() {
    }

    static String encodedTexture() {
        String json = "{\"timestamp\":1,\"profileId\":\"069a79f444e94726a5befca90e38aaf5\","
                + "\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/abc123\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
