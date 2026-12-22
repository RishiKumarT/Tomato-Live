package com.tomatolive.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
class EvalActorsContractTest {

    @Autowired
    RestTestClient http;

    @Autowired
    JwtDecoder tokens;

    @Autowired
    JdbcClient jdbc;

    @Test
    @SuppressWarnings("unchecked")
    void returnsExactlyTheFieldsInTheBrief() {
        Map<String, List<Map<String, Object>>> body = create("""
                {"riders": 3, "restaurants": 2, "customers": 4,
                 "near": {"lat": 17.4, "lng": 78.4}, "rider_capacity": 2}""")
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsOnlyKeys("riders", "restaurants", "customers");
        assertThat(body.get("riders")).hasSize(3).allSatisfy(rider -> {
            assertThat(rider).containsOnlyKeys("id", "token", "capacity").containsEntry("capacity", 2);
            assertToken(rider, "RIDER");
        });
        assertThat(body.get("restaurants")).hasSize(2).allSatisfy(restaurant -> {
            assertThat(restaurant).containsOnlyKeys("id", "token");
            assertToken(restaurant, "RESTAURANT");
            var location = jdbc.sql("SELECT lat, lng FROM restaurants WHERE user_id = ?")
                    .param(UUID.fromString((String) restaurant.get("id"))).query().singleRow();
            assertThat((Double) location.get("lat")).isBetween(17.38, 17.42);
            assertThat((Double) location.get("lng")).isBetween(78.38, 78.42);
        });
        assertThat(body.get("customers")).hasSize(4).allSatisfy(customer -> {
            assertThat(customer).containsOnlyKeys("id", "token");
            assertToken(customer, "CUSTOMER");
        });
    }

    @Test
    void countsAndCapacityAreOptional() {
        create("""
                {"riders": 1, "near": {"lat": 17.4, "lng": 78.4}}""")
                .expectStatus().isOk().expectBody()
                .jsonPath("$.riders[0].capacity").isEqualTo(2)
                .jsonPath("$.customers").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"riders\": 1}",
            "{\"riders\": -1, \"near\": {\"lat\": 17.4, \"lng\": 78.4}}",
            "{\"riders\": 100000, \"near\": {\"lat\": 17.4, \"lng\": 78.4}}",
            "{\"riders\": 1, \"near\": {\"lat\": 91, \"lng\": 78.4}}",
            "{\"riders\": 1, \"near\": {\"lat\": 17.4, \"lng\": 78.4}, \"rider_capacity\": 0}",
            "not json"})
    void rejectsInvalidBodies(String body) {
        create(body).expectStatus().isBadRequest().expectBody().jsonPath("$.error.code").isNotEmpty();
    }

    private void assertToken(Map<String, Object> actor, String role) {
        var jwt = tokens.decode((String) actor.get("token"));
        assertThat(jwt.getSubject()).isEqualTo(actor.get("id"));
        assertThat(jwt.getClaimAsString("role")).isEqualTo(role);
    }

    private RestTestClient.ResponseSpec create(String body) {
        return http.post().uri("/api/eval/actors").contentType(MediaType.APPLICATION_JSON).body(body).exchange();
    }
}
