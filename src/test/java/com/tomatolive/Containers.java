package com.tomatolive;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
class Containers {

    @Bean
    DynamicPropertyRegistrar aiProviders() {
        return properties -> {
            for (int i = 0; i < AiStub.PROVIDERS.size(); i++) {
                String prefix = "app.support.providers[" + i + "].";
                String name = AiStub.PROVIDERS.get(i);
                properties.add(prefix + "name", () -> name);
                properties.add(prefix + "url", () -> AiStub.urlOf(name));
                properties.add(prefix + "api-key", () -> name + "-test-key");
                properties.add(prefix + "model", () -> name + "-model");
            }
            properties.add("app.support.read-timeout", () -> "1s");
            properties.add("app.support.pause-after-failure", () -> "0s");
        };
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18-alpine");
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>("redis:8.12-alpine").withExposedPorts(6379);
    }
}
