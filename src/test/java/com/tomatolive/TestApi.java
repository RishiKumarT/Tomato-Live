package com.tomatolive;

import com.tomatolive.common.GeoPoint;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

public class TestApi {

    public static final String ORDER_TOTAL = "561.00";

    private final RestTestClient http;
    private final GeoPoint center;

    public TestApi(RestTestClient http) {
        this.http = http;
        var random = ThreadLocalRandom.current();
        this.center = new GeoPoint(random.nextDouble(-60, 60), random.nextDouble(-170, 170));
    }

    public record TestActor(UUID id, String token) {
    }

    @SuppressWarnings("unchecked")
    private TestActor create(String kind) {
        Map<String, List<Map<String, Object>>> body = post("/api/eval/actors", null, """
                {"%s": 1, "near": {"lat": %s, "lng": %s}}""".formatted(kind, center.lat(), center.lng()))
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        var actor = body.get(kind).getFirst();
        return new TestActor(UUID.fromString((String) actor.get("id")), (String) actor.get("token"));
    }

    public GeoPoint center() {
        return center;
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
        String body = orderBody(restaurant).replace("17.41", String.valueOf(center.lat() + 0.03))
                .replace("78.42", center.lng().toString());
        return UUID.fromString(placeOrder(customer, UUID.randomUUID().toString(), body)
                .expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id").toString());
    }

    public UUID acceptedOrder(TestActor customer, TestActor restaurant) {
        UUID order = placeOrder(customer, restaurant);
        webhook(paymentBody("paid-" + order, order, ORDER_TOTAL)).expectStatus().isOk();
        return order;
    }

    public UUID readyOrder(TestActor customer, TestActor restaurant) {
        UUID order = acceptedOrder(customer, restaurant);
        setStatus(order, restaurant.token(), "READY").expectStatus().isOk();
        return order;
    }

    @SuppressWarnings("unchecked")
    public Map<UUID, UUID> offersByOrder(TestActor rider) {
        Map<String, List<Map<String, String>>> body = get("/api/riders/" + rider.id() + "/offers", rider.token())
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return body.get("offers").stream().collect(Collectors.toMap(
                offer -> UUID.fromString(offer.get("order_id")), offer -> UUID.fromString(offer.get("offer_id"))));
    }

    public UUID awaitOffer(TestActor rider, UUID order) {
        Instant deadline = Instant.now().plusSeconds(10);
        while (Instant.now().isBefore(deadline)) {
            UUID offer = offersByOrder(rider).get(order);
            if (offer != null) {
                return offer;
            }
            LockSupport.parkNanos(20_000_000);
        }
        throw new AssertionError("Rider got no offer for order " + order);
    }

    public RestTestClient.ResponseSpec accept(TestActor rider, UUID offer) {
        return post("/api/riders/" + rider.id() + "/offers/" + offer + "/accept", rider.token(), "");
    }

    public void assign(TestActor rider, UUID order) {
        accept(rider, awaitOffer(rider, order)).expectStatus().isOk();
    }

    public static String paymentBody(String eventId, UUID orderId, String amount) {
        return """
                {"id": "%s", "type": "payment.succeeded", "data": {"order_id": "%s", "amount": %s}}"""
                .formatted(eventId, orderId, amount);
    }

    public RestTestClient.ResponseSpec webhook(String body) {
        return webhook(body, sign(Instant.now().getEpochSecond(), body));
    }

    public RestTestClient.ResponseSpec webhook(String body, String signature) {
        return http.post().uri("/api/payments/webhook").contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (signature != null) {
                        headers.set("X-Signature", signature);
                    }
                })
                .body(body.getBytes(StandardCharsets.UTF_8)).exchange();
    }

    public static String sign(long timestamp, String body) {
        return sign(IntegrationTest.WEBHOOK_SECRET, timestamp, body);
    }

    public static String sign(String secret, long timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hmac = mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(hmac);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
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

    public static String outcomeOf(RestTestClient.ResponseSpec response) {
        return response.expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody()
                .get("outcome").toString();
    }

    public static int statusOf(RestTestClient.ResponseSpec response) {
        return response.returnResult(String.class).getStatus().value();
    }
}
