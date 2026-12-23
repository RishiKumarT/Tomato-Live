package com.tomatolive;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

public class TestApi {

    private final RestTestClient http;

    public TestApi(RestTestClient http) {
        this.http = http;
    }

    public record TestActor(UUID id, String token) {
    }

    @SuppressWarnings("unchecked")
    private TestActor create(String kind) {
        Map<String, List<Map<String, Object>>> body = post("/api/eval/actors", null, """
                {"%s": 1, "near": {"lat": 17.4, "lng": 78.4}}""".formatted(kind))
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        var actor = body.get(kind).getFirst();
        return new TestActor(UUID.fromString((String) actor.get("id")), (String) actor.get("token"));
    }

    public TestActor customer() {
        return create("customers");
    }

    public TestActor restaurant() {
        return create("restaurants");
    }

    public TestActor rider() {
        return create("riders");
    }

    public String adminToken() {
        return post("/api/auth/login", null, """
                {"email": "%s", "password": "%s"}"""
                .formatted(IntegrationTest.ADMIN_EMAIL, IntegrationTest.ADMIN_PASSWORD))
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("token").toString();
    }

    public static String orderBody(TestActor restaurant) {
        return """
                {"restaurant_id": "%s",
                 "items": [{"name": "Biryani", "quantity": 2, "price": 250.50}, {"name": "Lassi", "quantity": 1, "price": 60}],
                 "delivery_location": {"lat": 17.41, "lng": 78.42}}""".formatted(restaurant.id());
    }

    public RestTestClient.ResponseSpec placeOrder(TestActor customer, String key, String body) {
        return send("/api/orders", customer.token(), body, headers -> headers.set("Idempotency-Key", key));
    }

    public UUID placeOrder(TestActor customer, TestActor restaurant) {
        return UUID.fromString(placeOrder(customer, UUID.randomUUID().toString(), orderBody(restaurant))
                .expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id").toString());
    }

    public RestTestClient.ResponseSpec setStatus(UUID orderId, String token, String status) {
        return post("/api/orders/" + orderId + "/status", token, "{\"status\": \"" + status + "\"}");
    }

    public RestTestClient.ResponseSpec post(String path, String token, String body) {
        return send(path, token, body, headers -> { });
    }

    public RestTestClient.ResponseSpec get(String path, String token) {
        return http.get().uri(path).headers(headers -> authorize(headers, token)).exchange();
    }

    private RestTestClient.ResponseSpec send(String path, String token, String body, Consumer<HttpHeaders> extra) {
        return http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> authorize(headers, token)).headers(extra).body(body).exchange();
    }

    private static void authorize(HttpHeaders headers, String token) {
        if (token != null) {
            headers.setBearerAuth(token);
        }
    }

    public static int statusOf(RestTestClient.ResponseSpec response) {
        return response.returnResult(String.class).getStatus().value();
    }
}
