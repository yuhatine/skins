package cv.yuhatine.skins.api;

import java.util.Objects;

/**
 * A signed {@code textures} profile property.
 *
 * <p>{@code value} is the base64 JSON payload (containing the skin URL and model
 * metadata) and {@code signature} is the Mojang signature. Signatures may be absent
 * for self-converted Bedrock skins; callers should always prefer passing both.</p>
 */
public record SkinTexture(String value, String signature, String textureHash, SkinModel model, String textureUrl) {

    public SkinTexture {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("texture value must not be blank");
        }
    }

    public boolean isSigned() {
        return signature != null && !signature.isBlank();
    }

    /** A short, stable, human-usable identifier (SHA-256 of the payload). */
    public String shortHash() {
        return textureHash == null ? "" : textureHash.substring(0, Math.min(8, textureHash.length()));
    }
}
