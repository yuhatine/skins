package cv.yuhatine.skins.common.validate;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

/**
 * Validates user-supplied skin URLs before they are handed to MineSkin.
 *
 * <p>Policy (defence in depth — MineSkin performs the actual fetch, but we refuse
 * obviously unsafe targets and never fetch the URL ourselves):</p>
 * <ul>
 *   <li>scheme {@code https} only;</li>
 *   <li>no credentials in the URL;</li>
 *   <li>port absent or {@code 443};</li>
 *   <li>host must be a DNS name, never an IP literal;</li>
 *   <li>host must not be a reserved/local suffix;</li>
 *   <li>every resolved address must be public (no loopback, private, link-local,
 *       multicast, unspecified);</li>
 *   <li>overall length ≤ 256 (MineSkin's limit).</li>
 * </ul>
 *
 * <p>Host resolution is injectable so unit tests can simulate DNS results without
 * network access.</p>
 */
public final class SkinUrlValidator {

    /** Max length accepted by MineSkin for URL mode. */
    public static final int MAX_LENGTH = 256;

    /** Resolves a hostname to addresses. Default implementation uses the JVM resolver. */
    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws java.net.UnknownHostException;
    }

    private static final List<String> BLOCKED_SUFFIXES = List.of(
            "localhost", "local", "internal", "lan", "home.arpa", "intranet",
            "private", "corp", "test", "example", "invalid");

    private final HostResolver resolver;

    public SkinUrlValidator() {
        this(host -> InetAddress.getAllByName(host));
    }

    public SkinUrlValidator(HostResolver resolver) {
        this.resolver = resolver;
    }

    public ValidationResult validate(String raw) {
        if (raw == null || raw.isBlank()) {
            return ValidationResult.fail(ValidationResult.Reason.BLANK);
        }
        String candidate = raw.trim();
        if (candidate.length() > MAX_LENGTH) {
            return ValidationResult.fail(ValidationResult.Reason.TOO_LONG);
        }

        final URI uri;
        try {
            uri = new URI(candidate);
        } catch (URISyntaxException ex) {
            return ValidationResult.fail(ValidationResult.Reason.INVALID_URL);
        }
        if (uri.getScheme() == null) {
            return ValidationResult.fail(ValidationResult.Reason.INVALID_URL);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            return ValidationResult.fail(ValidationResult.Reason.UNSUPPORTED_SCHEME);
        }
        if (uri.getRawUserInfo() != null) {
            return ValidationResult.fail(ValidationResult.Reason.CREDENTIALS_IN_URL);
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return ValidationResult.fail(ValidationResult.Reason.MISSING_HOST);
        }
        host = host.toLowerCase(java.util.Locale.ROOT);

        int port = uri.getPort() == -1 ? 443 : uri.getPort();
        if (port != 443) {
            return ValidationResult.fail(ValidationResult.Reason.UNSUPPORTED_PORT);
        }

        // Reject IP literals entirely (IPv4/IPv6 forms, including decimal tricks).
        if (isIpLiteral(host)) {
            return ValidationResult.fail(ValidationResult.Reason.IP_LITERAL);
        }

        final String checkedHost = host;
        if (BLOCKED_SUFFIXES.stream().anyMatch(s -> checkedHost.equals(s) || checkedHost.endsWith("." + s))) {
            return ValidationResult.fail(ValidationResult.Reason.BLOCKED_HOST);
        }

        final InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (Exception ex) {
            return ValidationResult.fail(ValidationResult.Reason.BLOCKED_HOST);
        }
        if (addresses == null || addresses.length == 0) {
            return ValidationResult.fail(ValidationResult.Reason.BLOCKED_HOST);
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                return ValidationResult.fail(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
            }
        }
        return ValidationResult.ok();
    }

    static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true; // IPv6 (and IPv6-ish) forms
        }
        if (!host.matches("[0-9.]+")) {
            return false;
        }
        // Decimal/octal/short IPv4 representations: any pure numeric dotted form.
        return true;
    }

    static boolean isPublic(InetAddress address) {
        return address != null
                && !address.isLoopbackAddress()
                && !address.isLinkLocalAddress()
                && !address.isSiteLocalAddress()
                && !address.isAnyLocalAddress()
                && !address.isMulticastAddress();
    }
}
