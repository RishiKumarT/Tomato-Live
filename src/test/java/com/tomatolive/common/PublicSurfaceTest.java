package com.tomatolive.common;

import com.tomatolive.IntegrationTest;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
@TestPropertySource(properties = "app.eval.enabled=false")
class PublicSurfaceTest {

    @Autowired
    RestTestClient http;

    @Test
    void evalHookDoesNotExistWhenDisabled() {
        http.post().uri("/api/eval/actors").contentType(MediaType.APPLICATION_JSON)
                .body("{\"near\": {\"lat\": 17.4, \"lng\": 78.4}}").exchange()
                .expectStatus().isNotFound().expectBody().jsonPath("$.error.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void docsAndHealthArePublic() {
        http.get().uri("/docs").exchange().expectStatus().is3xxRedirection();
        http.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk();
        http.get().uri("/openapi.json").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.paths['/api/auth/login']").exists();
        http.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    @Test
    void docsUseTheSameFieldNamesAsTheApi() {
        http.get().uri("/openapi.json").exchange().expectBody()
                .jsonPath("$.components.schemas.Error.properties.request_id").exists()
                .jsonPath("$.components.schemas.Error.properties.requestId").doesNotExist()
                .jsonPath("$.paths['/api/auth/login'].post.operationId").exists()
                .jsonPath("$.paths['/api/auth/login'].post.responses.default").exists();
    }

    @Test
    void urlsRejectedBeforeSpringMvcUseTheSameFormat() {
        http.get().uri(URI.create("/api/orders;x")).exchange().expectStatus().isBadRequest()
                .expectHeader().exists("X-Request-Id")
                .expectBody().jsonPath("$.error.code").isEqualTo("BAD_REQUEST")
                .jsonPath("$.error.request_id").isNotEmpty();
    }

    @Test
    void frameworkErrorsUseTheSameFormat() {
        http.get().uri("/api/auth/login").exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.error.code").isEqualTo("UNAUTHORIZED");
        http.post().uri("/api/auth/login").contentType(MediaType.TEXT_PLAIN).body("hi").exchange()
                .expectStatus().isEqualTo(415)
                .expectBody().jsonPath("$.error.code").isEqualTo("UNSUPPORTED_MEDIA_TYPE");
    }
}
