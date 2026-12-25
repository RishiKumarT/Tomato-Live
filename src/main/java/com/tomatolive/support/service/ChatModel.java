package com.tomatolive.support.service;

import com.tomatolive.support.config.SupportProperties;
import com.tomatolive.support.config.SupportProperties.Provider;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

class ChatModel {

    private static final Logger log = LoggerFactory.getLogger(ChatModel.class);
    private static final Duration LONGEST_PAUSE = Duration.ofHours(1);

    private final Provider provider;
    private final RestClient http;
    private final Duration pauseAfterFailure;
    private volatile Instant pausedUntil = Instant.MIN;

    ChatModel(Provider provider, SupportProperties properties) {
        this.provider = provider;
        this.pauseAfterFailure = properties.pauseAfterFailure();
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build());
        factory.setReadTimeout(properties.readTimeout());
        this.http = RestClient.builder().requestFactory(factory).baseUrl(provider.url())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + provider.apiKey()).build();
    }

    String name() {
        return provider.name();
    }

    boolean isAvailable() {
        return !provider.apiKey().isBlank() && Instant.now().isAfter(pausedUntil);
    }

    JsonNode reply(List<Object> messages) {
        try {
            JsonNode response = http.post().uri("/chat/completions").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("model", provider.model(), "messages", messages, "tools", OrderTools.DEFINITIONS,
                            "tool_choice", "auto", "reasoning_effort", "low", "max_completion_tokens", 1000))
                    .retrieve().body(JsonNode.class);
            JsonNode message = response == null ? null : response.path("choices").path(0).path("message");
            if (message == null || !message.isObject()) {
                throw new RestClientException("The reply has no message");
            }
            return message;
        } catch (RestClientException ex) {
            pause(ex);
            throw ex;
        }
    }

    private void pause(RestClientException ex) {
        Duration pause = pauseAfterFailure;
        String reason = ex.getClass().getSimpleName();
        if (ex instanceof HttpClientErrorException refused) {
            reason = refused.getStatusCode().toString();
            pause = retryAfter(refused.getResponseHeaders());
        }
        pausedUntil = Instant.now().plus(pause);
        log.warn("AI provider {} failed ({}), paused for {} s", provider.name(), reason, pause.toSeconds());
    }

    private Duration retryAfter(HttpHeaders headers) {
        String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null || !value.matches("\\d{1,9}")) {
            return pauseAfterFailure;
        }
        Duration wait = Duration.ofSeconds(Long.parseLong(value));
        return wait.compareTo(LONGEST_PAUSE) > 0 ? LONGEST_PAUSE : wait;
    }
}
