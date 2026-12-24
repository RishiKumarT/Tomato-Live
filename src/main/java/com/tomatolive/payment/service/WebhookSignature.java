package com.tomatolive.payment.service;

import com.tomatolive.common.ApiException;
import com.tomatolive.payment.config.PaymentProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
class WebhookSignature {

    private static final String ALGORITHM = "HmacSHA256";
    private static final Pattern HEADER = Pattern.compile("t=(\\d{1,12}),\\s*v1=([0-9a-fA-F]{64})");

    private final SecretKeySpec key;
    private final Duration tolerance;

    WebhookSignature(PaymentProperties properties) {
        this.key = new SecretKeySpec(properties.webhookSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM);
        this.tolerance = properties.timestampTolerance();
    }

    void verify(String header, byte[] body, Instant now) {
        Matcher parts = HEADER.matcher(header == null ? "" : header.strip());
        if (!parts.matches()
                || !MessageDigest.isEqual(hmac(parts.group(1), body), HexFormat.of().parseHex(parts.group(2)))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "X-Signature is missing or wrong");
        }
        Instant signedAt = Instant.ofEpochSecond(Long.parseLong(parts.group(1)));
        if (Duration.between(signedAt, now).abs().compareTo(tolerance) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STALE_TIMESTAMP",
                    "The signature timestamp is too far from the current time");
        }
    }

    private byte[] hmac(String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
