package io.github.rovshandev.instantpay.account;

import io.github.rovshandev.instantpay.common.ApiException;
import io.github.rovshandev.instantpay.webhook.Signature;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AliasTest {

    @ParameterizedTest
    @CsvSource({
            "PHONE, '+994 55 111-22-33', +994551112233",
            "PHONE, '+994(55)1112233', +994551112233",
            "EMAIL, ' Aysel@Example.AZ ', aysel@example.az",
            "FIN, 5abc123, 5ABC123",
            "VOEN, 1234567891, 1234567891"
    })
    void aliasesAreStoredInOneNormalForm(AliasType type, String raw, String expected) {
        assertThat(type.normalize(raw)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"PHONE, 0551112233", "PHONE, +99455111223", "EMAIL, aysel.example.az", "FIN, 5ABC12", "VOEN, 12345"})
    void wrongFormatsAreRefused(AliasType type, String raw) {
        assertThatThrownBy(() -> type.normalize(raw)).isInstanceOf(ApiException.class);
    }

    @Test
    void namesAreMasked() {
        assertThat(AccountController.mask("Aysel Məmmədova")).isEqualTo("Aysel M.");
        assertThat(AccountController.mask("Kafe Ləzzət MMC")).isEqualTo("Kafe L. M.");
        assertThat(AccountController.mask("Nigar")).isEqualTo("Nigar");
    }

    @Test
    void signatureIsHmacSha256() {
        // Known value: HMAC-SHA256("key", "The quick brown fox jumps over the lazy dog")
        assertThat(Signature.sign("key", "The quick brown fox jumps over the lazy dog"))
                .isEqualTo("sha256=f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }
}
