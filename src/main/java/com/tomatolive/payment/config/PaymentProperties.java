package com.tomatolive.payment.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.payment")
public record PaymentProperties(String webhookSecret, Duration timestampTolerance) {
}
