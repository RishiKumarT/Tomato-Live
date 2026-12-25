package com.tomatolive.dispatch.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.dispatch")
public record DispatchProperties(double radiusKm, Duration offerTtl, Duration lease, Duration reassignAfter,
        Duration giveUpAfter) {
}
