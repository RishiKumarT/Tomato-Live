package com.tomatolive.tracking.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.tracking")
public record TrackingProperties(double speedKmh, double detourFactor, Duration preparationTime,
        Duration findingRiderTime, Duration promiseMargin) {
}
