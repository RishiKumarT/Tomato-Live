package com.tomatolive.support.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.support")
public record SupportProperties(List<Provider> providers, Duration connectTimeout, Duration readTimeout,
        Duration totalTimeout, Duration pauseAfterFailure) {

    public record Provider(String name, String url, String apiKey, String model) {
    }
}
