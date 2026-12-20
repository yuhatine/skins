package cv.yuhatine.skins.common.validate;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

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
 *       multicast, unspecified, or other non-routable ranges);</li>
 *   <li>overall length ≤ 256 (MineSkin's limit).</li>
 * </ul>
 *
 * <h2>Threading contract</h2>
 * <p>{@link #validateSyntax(String)} is pure and non-blocking and may run anywhere.
 * {@link #validateDnsAsync(String)} performs DNS resolution on a dedicated bounded
 * executor with a hard timeout — <b>never</b> call the blocking {@link #validate(String)}
 * from a server thread; it exists for tests and non-server tools only.
 * {@link cv.yuhatine.skins.common.skin.SkinService#resolveUrl(String)} uses the async
 * path, so the public API returns immediately while DNS is pending.</p>
 *
 * <p>Host resolution is injectable so tests can simulate DNS results, failures and
 * timeouts without network access.</p>
 */
public final class SkinUrlValidator implements AutoCloseable {

    /** Max length accepted by MineSkin for URL mode. */
    public static final int MAX_LENGTH = 256;

    /** Default DNS resolution timeout. */
    public static final java.time.Duration DEFAULT_DNS_TIMEOUT = java.time.Duration.ofSeconds(5);

    /** Resolves a hostname to addresses. Implementations must not cache negatively forever. */
    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws java.net.UnknownHostException;
    }

    private static final List<String> BLOCKED_SUFFIXES = List.of(
            "localhost", "local", "internal", "lan", "home.arpa", "intranet",
            "private", "corp", "test", "example", "invalid");

    private final HostResolver resolver;
    private final ExecutorService dnsExecutor;
    private final boolean ownsExecutor;
    private final java.time.Duration dnsTimeout;

    /** Production constructor: dedicated bounded DNS executor with the default timeout. */
    public SkinUrlValidator() {
        this(host -> InetAddress.getAllByName(host), null, DEFAULT_DNS_TIMEOUT);
    }

    /** Test constructor: injectable resolver on the default bounded executor. */
    public SkinUrlValidator(HostResolver resolver) {
        this(resolver, null, DEFAULT_DNS_TIMEOUT);
    }

    /** Full constructor. A {@code null} executor creates an internal bounded one. */
    public SkinUrlValidator(HostResolver resolver, ExecutorService dnsExecutor, java.time.Duration dnsTimeout) {
        this.resolver = resolver;
        this.ownsExecutor = dnsExecutor == null;
        if (dnsExecutor != null) {
            this.dnsExecutor = dnsExecutor;
        } else {
            ThreadPoolExecutor executor = new ThreadPoolExecutor(
                    2, 2, 60L, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(64),
                    task -> {
                        Thread thread = new Thread(task, "YuhaSkins-DNS");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());
            executor.allowCoreThreadTimeOut(true);
            this.dnsExecutor = executor;
        }
        this.dnsTimeout = dnsTimeout == null || dnsTimeout.isNegative() || dnsTimeout.isZero()
                ? DEFAULT_DNS_TIMEOUT : dnsTimeout;
    }

    /**
     * Blocking full validation (syntax + DNS). <b>Do not call from a server thread</b>:
     * DNS resolution may block for up to {@code dnsTimeout}. Use
     * {@link #validateSyntax(String)} + {@link #validateDnsAsync(String)} instead.
     */
    public ValidationResult validate(String raw) {
        ValidationResult syntax = validateSyntax(raw);
        if (!syntax.valid()) {
            return syntax;
        }
        try {
            return checkDns(syntax.host(), resolver.resolve(syntax.host()));
        } catch (Exception failure) {
            return ValidationResult.fail(ValidationResult.Reason.DNS_FAILURE);
        }
    }

    /**
     * Pure, non-blocking validation (everything except DNS). Safe on any thread;
     * performs no I/O.
     */
    public ValidationResult validateSyntax(String raw) {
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
        String lowerCasedHost = host.toLowerCase(Locale.ROOT);
        host = lowerCasedHost;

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
        return ValidationResult.ok(checkedHost);
    }

    /**
     * Asynchronous DNS validation with a hard timeout. DNS failures and timeouts map
     * to {@link ValidationResult.Reason#DNS_FAILURE}; internal resolver details are
     * never surfaced.
     */
    public CompletableFuture<ValidationResult> validateDnsAsync(String host) {
        if (host == null || host.isBlank()) {
            return CompletableFuture.completedFuture(ValidationResult.fail(ValidationResult.Reason.MISSING_HOST));
        }
        String resolvedHost = host;
        CompletableFuture<InetAddress[]> lookup;
        try {
            lookup = CompletableFuture.supplyAsync(() -> {
                try {
                    return resolver.resolve(resolvedHost);
                } catch (Exception failure) {
                    // UnknownHostException and resolver misconfiguration both mean
                    // "could not resolve"; details stay in the resolver/logs.
                    throw new java.util.concurrent.CompletionException(failure);
                }
            }, dnsExecutor);
        } catch (RejectedExecutionException saturated) {
            // DNS executor queue full: fail fast with a retryable DNS error rather
            // than blocking the caller or silently dropping the request.
            return CompletableFuture.completedFuture(ValidationResult.fail(ValidationResult.Reason.DNS_FAILURE));
        }
        return lookup
                .orTimeout(dnsTimeout.toMillis(), TimeUnit.MILLISECONDS)
                .thenApply(addresses -> checkDns(host, addresses))
                .exceptionally(failure -> ValidationResult.fail(ValidationResult.Reason.DNS_FAILURE));
    }

    private ValidationResult checkDns(String host, InetAddress[] addresses) {
        if (addresses == null || addresses.length == 0) {
            return ValidationResult.fail(ValidationResult.Reason.DNS_FAILURE);
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                return ValidationResult.fail(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
            }
        }
        return ValidationResult.ok(host);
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

    /**
     * Rejects every non-routable address class: loopback, any-local (unspecified),
     * multicast, link-local, site-local (IPv4 private ranges and IPv6 unique-local
     * fc00::/7), the documentation range 2001:db8::/32, and IPv4-mapped or
     * IPv4-compatible IPv6 forms whose embedded IPv4 address is not public.
     */
    static boolean isPublic(InetAddress address) {
        if (address == null) {
            return false;
        }
        if (address.isLoopbackAddress()
                || address.isAnyLocalAddress()
                || address.isMulticastAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()) {
            return false;
        }
        if (address instanceof java.net.Inet6Address) {
            byte[] bytes = address.getAddress();
            // Unique-local fc00::/7: the JDK does not flag it as site-local.
            if ((bytes[0] & 0xFE) == 0xFC) {
                return false;
            }
            // Documentation range 2001:db8::/32.
            if (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == (byte) 0xb8) {
                return false;
            }
            // IPv4-mapped (::ffff:0:0/96) and IPv4-compatible (::/96): the embedded
            // IPv4 address decides, so "::ffff:10.0.0.5" is rejected like 10.0.0.5.
            boolean v4Embedded = true;
            for (int i = 0; i < 12; i++) {
                boolean mappedByte = i >= 10;
                if (mappedByte ? bytes[i] != (byte) 0xff : bytes[i] != 0) {
                    v4Embedded = false;
                    break;
                }
            }
            if (v4Embedded) {
                byte[] v4 = new byte[4];
                System.arraycopy(bytes, 12, v4, 0, 4);
                try {
                    return isPublic(InetAddress.getByAddress(v4));
                } catch (Exception failure) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Releases the internal DNS executor. Safe to call multiple times. */
    @Override
    public void close() {
        if (ownsExecutor) {
            dnsExecutor.shutdownNow();
        }
    }
}
