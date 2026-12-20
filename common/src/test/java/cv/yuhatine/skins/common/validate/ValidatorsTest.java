package cv.yuhatine.skins.common.validate;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;

class ValidatorsTest {

    @Test
    void usernamesFollowMojangRules() {
        assertThat(UsernameValidator.isValid("Notch")).isTrue();
        assertThat(UsernameValidator.isValid("a")).isTrue();
        assertThat(UsernameValidator.isValid("Player_123456789")).isTrue();
        assertThat(UsernameValidator.isValid("")).isFalse();
        assertThat(UsernameValidator.isValid(null)).isFalse();
        assertThat(UsernameValidator.isValid("abcdefghijklmnopq")).isFalse(); // 17 chars
        assertThat(UsernameValidator.isValid("a b")).isFalse();
        assertThat(UsernameValidator.isValid("naïve")).isFalse();
        assertThat(UsernameValidator.isValid("../etc")).isFalse();
        assertThat(UsernameValidator.validate("  ").reason()).isEqualTo(ValidationResult.Reason.BLANK);
        assertThat(UsernameValidator.validate("waytoolongusername").reason())
                .isEqualTo(ValidationResult.Reason.TOO_LONG);
        assertThat(UsernameValidator.validate("bad-name").reason())
                .isEqualTo(ValidationResult.Reason.INVALID_USERNAME);
    }

    private static SkinUrlValidator validatorReturning(String ip) {
        return new SkinUrlValidator(host -> new InetAddress[]{InetAddress.getByName(ip)});
    }

    @Test
    void skinUrlAcceptsPublicHttps() {
        SkinUrlValidator validator = validatorReturning("93.184.216.34");
        assertThat(validator.validate("https://example.com/skin.png").valid()).isTrue();
        assertThat(validator.validate("  https://i.imgur.com/abc.png  ").valid()).isTrue();
        assertThat(validator.validate("https://example.com:443/skin.png").valid()).isTrue();
    }

    @Test
    void skinUrlRejectsUnsafeInputs() {
        SkinUrlValidator validator = validatorReturning("93.184.216.34");
        assertThat(validator.validate(null).reason()).isEqualTo(ValidationResult.Reason.BLANK);
        assertThat(validator.validate("http://example.com/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.UNSUPPORTED_SCHEME);
        assertThat(validator.validate("file:///etc/passwd").reason())
                .isEqualTo(ValidationResult.Reason.UNSUPPORTED_SCHEME);
        assertThat(validator.validate("https://user:pass@example.com/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.CREDENTIALS_IN_URL);
        assertThat(validator.validate("https://example.com:8443/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.UNSUPPORTED_PORT);
        assertThat(validator.validate("https://127.0.0.1/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.IP_LITERAL);
        assertThat(validator.validate("https://[::1]/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.IP_LITERAL);
        assertThat(validator.validate("https://2130706433/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.IP_LITERAL);
        assertThat(validator.validate("https://localhost/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.BLOCKED_HOST);
        assertThat(validator.validate("https://metadata.google.internal/x.png").reason())
                .isEqualTo(ValidationResult.Reason.BLOCKED_HOST);
        assertThat(validator.validate("https://example.com/" + "a".repeat(300)).reason())
                .isEqualTo(ValidationResult.Reason.TOO_LONG);
        assertThat(validator.validate("not a url").reason()).isEqualTo(ValidationResult.Reason.INVALID_URL);
    }

    @Test
    void skinUrlRejectsHostsResolvingToPrivateAddresses() {
        assertThat(validatorReturning("10.0.0.5").validate("https://cdn.skinhost.net/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
        assertThat(validatorReturning("192.168.1.20").validate("https://cdn.skinhost.net/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
        assertThat(validatorReturning("169.254.169.254").validate("https://cdn.skinhost.net/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
        assertThat(validatorReturning("127.0.0.1").validate("https://cdn.skinhost.net/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
        SkinUrlValidator mixed = new SkinUrlValidator(host -> new InetAddress[]{
                InetAddress.getByName("93.184.216.34"), InetAddress.getByName("10.1.2.3")});
        assertThat(mixed.validate("https://cdn.skinhost.net/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.PUBLIC_HOST_REQUIRED);
        SkinUrlValidator unresolvable = new SkinUrlValidator(host -> {
            throw new UnknownHostException(host);
        });
        // DNS failures are typed separately from policy blocks (remediation R1).
        assertThat(unresolvable.validate("https://nope.unreachable-host.net/skin.png").reason())
                .isEqualTo(ValidationResult.Reason.DNS_FAILURE);
    }
}
