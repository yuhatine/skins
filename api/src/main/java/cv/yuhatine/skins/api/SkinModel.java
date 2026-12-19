package cv.yuhatine.skins.api;

/**
 * Minecraft skin model variant.
 */
public enum SkinModel {
    CLASSIC("default"),
    SLIM("slim");

    private final String textureMetadataModel;

    SkinModel(String textureMetadataModel) {
        this.textureMetadataModel = textureMetadataModel;
    }

    /** The {@code metadata.model} value used inside the decoded textures JSON. */
    public String textureMetadataModel() {
        return textureMetadataModel;
    }

    public static SkinModel fromMetadata(String model) {
        return "slim".equalsIgnoreCase(model) ? SLIM : CLASSIC;
    }
}
