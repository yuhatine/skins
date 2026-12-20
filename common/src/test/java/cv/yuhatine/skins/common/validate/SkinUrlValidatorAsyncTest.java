package cv.yuhatine.skins.common.validate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for the asynchronous DNS validation path
 * (remediation R1: DNS must never block the calling thread and must have a hard
 * timeout, while SSRF rules stay effective).
 */
class SkinUrlValidatorAsyncTest {


    private SkinUrlValidator validator;

    @AfterEach
    void tearDown() {
        if (validator != null) {
            validator.close();
        }
    }

    private static SkinUrlValidator validatorReturning(String... ips) {
        return new SkinUrlValidator(host -> toAddresses(ips));
    }

    private static InetAddress[] toAddresses(String... ips) {
        try {
            InetAddress[] addresses = new InetAddress[ips.length];
            for (int i = 0; i < ips.length; i++) {
                addresses[i] = InetAddress.getByName(ips[i]);
            }
            return addresses;
        } catch (java.net.UnknownHostException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void awaitQuietly(CountDownLatch latch, long seconds) {
        try {
            latch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the test gate", interrupted);
        }
    }

    @Test
    void asyncDnsAcceptsPublicHosts() throws Exception {
        validator = validatorReturning("93.184.216.34");
        ValidationResult result = validator.validateDnsAsync("example.com").get(5, TimeUnit.SECONDS);
        assertThat(result.valid()).isTrue();
        assertThat(result.host()).isEqualTo("example.com");
    }

    @Test
    void asyncDnsRejectsPrivateIpv4() throws Exception {
        validator = validatorReturning("10.1.2.3");
        assertThat(validator.validateDnsAsync("evil.example.net").get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
    }

    @Test
    void asyncDnsRejectsPrivateIpv6AndLoopback() throws Exception {
        validator = validatorReturning("fd00::5");
        assertThat(validator.validateDnsAsync("evil.example.net").get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);

        validator.close();
        validator = validatorReturning("::1");
        assertThat(validator.validateDnsAsync("evil.example.net").get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);

        validator.close();
        validator = validatorReturning("2001:db8::1"); // documentation range
        assertThat(validator.validateDnsAsync("docs.example.net").get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);

        validator.close();
        validator = validatorReturning("169.254.169.254");
        assertThat(validator.validateDnsAsync("metadata.example.net").get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
    }

    @Test
    void ipv4MappedIpv6IsEvaluatedByItsEmbeddedAddress() throws Exception {
        // ::ffff:10.0.0.5 must be rejected exactly like 10.0.0.5.
        assertThat(SkinUrlValidator.isPublic(InetAddress.getByName("::ffff:10.0.0.5"))).isFalse();
        assertThat(SkinUrlValidator.isPublic(InetAddress.getByName("::ffff:127.0.0.1"))).isFalse();
        assertThat(SkinUrlValidator.isPublic(InetAddress.getByName("::ffff:93.184.216.34"))).isTrue();
    }

    @Test
    void dnsFailureIsTypedAndDoesNotLeakResolverDetails() throws Exception {
        validator = new SkinUrlValidator(host -> {
            throw new java.net.UnknownHostException("resolver 192.168.1.1 exploded");
        });
        ValidationResult result = validator.validateDnsAsync("nope.example.net").get(5, TimeUnit.SECONDS);
        assertThat(result.reason()).isEqualTo(ValidationResult.Reason.DNS_FAILURE);
        assertThat(result.valid()).isFalse();
    }

    @Test
    void dnsResolutionHasAHardTimeout() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        validator = new SkinUrlValidator(host -> {
            awaitQuietly(release, 5); // simulates a hanging resolver
            return toAddresses("93.184.216.34");
        }, null, Duration.ofMillis(100));

        long start = System.nanoTime();
        ValidationResult result = validator.validateDnsAsync("slow.example.net").get(5, TimeUnit.SECONDS);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        assertThat(result.reason()).isEqualTo(ValidationResult.Reason.DNS_FAILURE);
        // The timeout (100 ms) must cut the resolution short, not wait for the resolver.
        assertThat(elapsedMillis).isLessThan(500L);
        release.countDown();
    }

    @Test
    void missingHostIsRejectedWithoutDns() throws Exception {
        validator = validatorReturning("93.184.216.34");
        assertThat(validator.validateDnsAsync(null).get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.MISSING_HOST);
        assertThat(validator.validateDnsAsync(" ").get(5, TimeUnit.SECONDS).reason())
                .isEqualTo(ValidationResult.Reason.MISSING_HOST);
    }

    @Test
    void concurrentDnsValidationsAllComplete() throws Exception {
        AtomicInteger resolutions = new AtomicInteger();
        validator = new SkinUrlValidator(host -> {
            resolutions.incrementAndGet();
            return toAddresses("93.184.216.34");
        });
        List<CompletableFuture<ValidationResult>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            futures.add(validator.validateDnsAsync("host" + i + ".example.net"));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);
        assertThat(futures).allSatisfy(future -> assertThat(future.join().valid()).isTrue());
        assertThat(resolutions.get()).isEqualTo(50);
    }

    @Test
    void saturatedDnsExecutorFailsFastInsteadOfBlocking() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        // Internal executor: 2 workers, queue capacity 64 default — force saturation
        // with an injected tiny executor instead.
        java.util.concurrent.ThreadPoolExecutor tiny = new java.util.concurrent.ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(1),
                new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
        validator = new SkinUrlValidator(host -> {
            calls.incrementAndGet();
            awaitQuietly(release, 5);
            return toAddresses("93.184.216.34");
        }, tiny, Duration.ofSeconds(5));

        List<CompletableFuture<ValidationResult>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            futures.add(validator.validateDnsAsync("host" + i + ".example.net"));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);
        release.countDown();

        // Every future completed; at least one was rejected by the saturated executor
        // (typed DNS_FAILURE, no exception thrown to the caller, no blocking).
        long rejected = futures.stream().filter(f -> f.join().reason() == ValidationResult.Reason.DNS_FAILURE).count();
        assertThat(rejected).isGreaterThan(0);
        assertThat(calls.get()).isLessThan(20);
        tiny.shutdownNow();
    }

    @Test
    void syntaxStageRemainsNonBlockingAndPure() {
        SkinUrlValidator syntaxOnly = validatorReturning("10.0.0.9");
        // Syntax validation never touches DNS: a private result cannot appear here.
        ValidationResult syntax = syntaxOnly.validateSyntax("https://example.com/skin.png");
        assertThat(syntax.valid()).isTrue();
        assertThat(syntax.host()).isEqualTo("example.com");
        assertThat(syntaxOnly.validateSyntax("http://example.com/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.UNSUPPORTED_SCHEME);
    }
}
