package cv.yuhatine.skins.common.net;

/** Shared fixtures for texture-property tests. */
final class TextureTestSupport {

    private TextureTestSupport() {
    }

    static String encode(String json) {
        return java.util.Base64.getEncoder().encodeToString(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static String textureJson(String skinUrl, String model) {
        String metadata = model == null ? "" : ",\"metadata\":{\"model\":\"" + model + "\"}";
        return "{\"timestamp\":1700000000000,\"profileId\":\"069a79f444e94726a5befca90e38aaf5\","
                + "\"profileName\":\"Notch\",\"textures\":{\"SKIN\":{\"url\":\"" + skinUrl + "\"" + metadata + "}}}";
    }
}
