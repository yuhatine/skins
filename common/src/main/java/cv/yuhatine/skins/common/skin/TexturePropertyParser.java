package cv.yuhatine.skins.common.skin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinModel;
import cv.yuhatine.skins.api.SkinTexture;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

/**
 * Parses and validates Minecraft {@code textures} profile properties.
 *
 * <p>A texture property is only accepted when its value is valid base64 JSON with a
 * {@code textures.SKIN.url} pointing at the official texture host (or an explicitly
 * allowed extra host for Bedrock conversions) and its sizes are within bounds.
 * Nothing from an external API is trusted without passing through this class.</p>
 */
public final class TexturePropertyParser {

    public static final int MAX_VALUE_LENGTH = 4096;
    public static final int MAX_SIGNATURE_LENGTH = 2048;
    public static final String DEFAULT_TEXTURE_HOST = "textures.minecraft.net";
    private static final Set<String> EXTRA_DEFAULT_HOSTS = Set.of();

    public record Parsed(String textureUrl, SkinModel model, String textureHash, String skinId) {
    }

    private TexturePropertyParser() {
    }

    /**
     * Builds a validated {@link SkinTexture} from a raw value/signature pair.
     *
     * @throws SkinApiException with reason {@code INVALID_TEXTURE} when malformed
     */
    public static SkinTexture toSkinTexture(String value, String signature) throws SkinApiException {
        return toSkinTexture(value, signature, EXTRA_DEFAULT_HOSTS);
    }

    public static SkinTexture toSkinTexture(String value, String signature, Set<String> extraAllowedHosts)
            throws SkinApiException {
        if (value == null || value.isBlank() || value.length() > MAX_VALUE_LENGTH) {
            throw invalid("texture value missing or too large");
        }
        if (signature != null && signature.length() > MAX_SIGNATURE_LENGTH) {
            throw invalid("texture signature too large");
        }
        Parsed parsed = parse(value, extraAllowedHosts);
        String hash = sha256Hex(value + "\n" + (signature == null ? "" : signature));
        return new SkinTexture(value, signature, hash, parsed.model(), parsed.textureUrl());
    }

    public static Parsed parse(String value) throws SkinApiException {
        return parse(value, EXTRA_DEFAULT_HOSTS);
    }

    public static Parsed parse(String value, Set<String> extraAllowedHosts) throws SkinApiException {
        if (value == null || value.isBlank() || value.length() > MAX_VALUE_LENGTH) {
            throw invalid("texture value missing or too large");
        }
        final JsonObject root;
        try {
            byte[] decoded = Base64.getDecoder().decode(value.trim());
            JsonElement element = JsonParser.parseString(new String(decoded, StandardCharsets.UTF_8));
            if (!element.isJsonObject()) {
                throw invalid("texture payload is not a JSON object");
            }
            root = element.getAsJsonObject();
        } catch (IllegalArgumentException ex) {
            throw invalid("texture value is not valid base64");
        } catch (RuntimeException ex) {
            throw invalid("texture value is not valid JSON");
        }

        JsonObject textures = asObject(root.get("textures"));
        if (textures == null) {
            throw invalid("texture payload has no textures object");
        }
        JsonObject skin = asObject(textures.get("SKIN"));
        if (skin == null) {
            throw invalid("texture payload has no SKIN entry");
        }
        String url = asString(skin.get("url"));
        if (url == null || url.isBlank()) {
            throw invalid("texture payload has no skin URL");
        }
        if (!isAllowedTextureUrl(url, extraAllowedHosts)) {
            throw invalid("skin URL host is not allowed: " + safeHost(url));
        }

        SkinModel model = SkinModel.CLASSIC;
        JsonObject metadata = asObject(skin.get("metadata"));
        if (metadata != null) {
            String rawModel = asString(metadata.get("model"));
            if (rawModel != null) {
                model = SkinModel.fromMetadata(rawModel);
            }
        }

        String skinId = asString(root.get("profileId"));
        return new Parsed(normalizeTextureUrl(url), model, extractHash(url), skinId);
    }

    /**
     * Accepts only {@code http(s)://textures.minecraft.net/texture/<hash>} or hosts in
     * {@code extraAllowedHosts} (used for converted Bedrock skins).
     */
    public static boolean isAllowedTextureUrl(String url, Set<String> extraAllowedHosts) {
        final URI uri;
        try {
            uri = new URI(url);
        } catch (Exception ex) {
            return false;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null) {
            return false;
        }
        if (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https")) {
            return false;
        }
        host = host.toLowerCase(Locale.ROOT);
        boolean official = host.equals(DEFAULT_TEXTURE_HOST)
                && uri.getPath() != null
                && uri.getPath().startsWith("/texture/")
                && uri.getPath().length() > "/texture/".length();
        if (official) {
            return true;
        }
        return extraAllowedHosts != null
                && extraAllowedHosts.contains(host)
                && uri.getPath() != null
                && !uri.getPath().isBlank();
    }

    public static String normalizeTextureUrl(String url) {
        if (url != null && url.startsWith("http://")) {
            return "https://" + url.substring("http://".length());
        }
        return url;
    }

    /** Extracts the hash segment after {@code /texture/} (or the last path segment). */
    public static String extractHash(String url) {
        if (url == null) {
            return "";
        }
        int idx = url.indexOf("/texture/");
        if (idx >= 0) {
            String rest = url.substring(idx + "/texture/".length());
            int slash = rest.indexOf('/');
            return slash >= 0 ? rest.substring(0, slash) : rest;
        }
        int slash = url.lastIndexOf('/');
        return slash >= 0 ? url.substring(slash + 1) : url;
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String asString(JsonElement element) {
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    private static String safeHost(String url) {
        try {
            return String.valueOf(new URI(url).getHost());
        } catch (Exception ex) {
            return "?";
        }
    }

    private static SkinApiException invalid(String message) {
        return new SkinApiException(SkinApiException.Reason.INVALID_TEXTURE, message);
    }
}
