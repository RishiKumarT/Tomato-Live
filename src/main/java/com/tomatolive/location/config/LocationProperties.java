package com.tomatolive.location.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.location")
public record LocationProperties(Duration onlineWindow, Duration forgetAfter) {
}
