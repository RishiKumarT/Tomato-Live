package com.tomatolive.ratelimit.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(Duration pauseAfterFailure, Limit login, Limit user, Limit support) {

    public record Limit(int burst, int perMinute) {
    }
}
