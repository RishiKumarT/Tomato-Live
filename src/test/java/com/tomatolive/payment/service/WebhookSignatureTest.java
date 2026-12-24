package com.tomatolive.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.tomatolive.common.ApiException;
import com.tomatolive.payment.config.PaymentProperties;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class WebhookSignatureTest {

    private static final byte[] BODY = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
    private static final Instant SIGNED_AT = Instant.ofEpochSecond(1_800_000_000);
    private static final String HMAC_FROM_OPENSSL = "b7ee98cb0e681b43643f7f8347240ce0e516a114043fd00c7f1a9504cadcd16e";
    private static final String HEADER = "t=1800000000,v1=" + HMAC_FROM_OPENSSL;

    private final WebhookSignature signature =
            new WebhookSignature(new PaymentProperties("unit-test-secret", Duration.ofMinutes(5)));

    @Test
    void acceptsASignatureMadeByAnotherTool() {
        assertThatCode(() -> signature.verify(HEADER, BODY, SIGNED_AT)).doesNotThrowAnyException();
        assertThatCode(() -> signature.verify("t=1800000000, v1=" + HMAC_FROM_OPENSSL.toUpperCase(), BODY, SIGNED_AT))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "t=1800000000", "v1=" + HMAC_FROM_OPENSSL, "t=,v1=" + HMAC_FROM_OPENSSL,
            "t=1800000001,v1=" + HMAC_FROM_OPENSSL, "t=1800000000,v1=00", "t=1800000000,v1=zz",
            "t=99999999999999999999,v1=" + HMAC_FROM_OPENSSL,
            "t=1800000000,v1=0000000000000000000000000000000000000000000000000000000000000000"})
    void rejectsMissingMalformedAndWrongSignatures(String header) {
        assertRejected("INVALID_SIGNATURE", header, BODY, SIGNED_AT);
    }

    @Test
    void rejectsAChangedBodyAndAnotherSecret() {
        assertRejected("INVALID_SIGNATURE", HEADER, "{\"id\":\"evt_2\"}".getBytes(StandardCharsets.UTF_8), SIGNED_AT);
        var other = new WebhookSignature(new PaymentProperties("another-secret", Duration.ofMinutes(5)));
        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> other.verify(HEADER, BODY, SIGNED_AT));
    }

    @Test
    void allowsFiveMinutesEitherWay() {
        assertThatCode(() -> signature.verify(HEADER, BODY, SIGNED_AT.plusSeconds(300))).doesNotThrowAnyException();
        assertThatCode(() -> signature.verify(HEADER, BODY, SIGNED_AT.minusSeconds(300))).doesNotThrowAnyException();
        assertRejected("STALE_TIMESTAMP", HEADER, BODY, SIGNED_AT.plusSeconds(301));
        assertRejected("STALE_TIMESTAMP", HEADER, BODY, SIGNED_AT.minusSeconds(301));
    }

    private void assertRejected(String code, String header, byte[] body, Instant now) {
        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> signature.verify(header, body, now))
                .satisfies(ex -> assertThat(ex.code()).isEqualTo(code));
    }
}
