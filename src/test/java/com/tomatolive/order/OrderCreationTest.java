package com.tomatolive.order;

import static com.tomatolive.TestApi.orderBody;
import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
class OrderCreationTest {

    @Autowired
    RestTestClient http;

    @Autowired
    JdbcClient jdbc;

    TestApi api;
    TestActor customer;
    TestActor restaurant;

    @BeforeEach
    void createActors() {
        api = new TestApi(http);
        customer = api.customer();
        restaurant = api.restaurant();
    }

    @Test
    void createsAnOrderAndComputesTheTotal() {
        Map<?, ?> created = api.placeOrder(customer, "key-1", orderBody(restaurant)).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody();

        assertThat(created.get("status")).isEqualTo("PLACED");
        assertThat(created.get("total")).isEqualTo(561.0);
        api.get("/api/orders/" + created.get("id"), customer.token()).expectStatus().isOk()
                .expectBody(Map.class).isEqualTo(created);
    }

    @Test
    void repeatingAKeyReturnsTheSameOrder() {
        Map<?, ?> first = api.placeOrder(customer, "key-1", orderBody(restaurant)).expectStatus().isCreated()
                .expectHeader().valueEquals("Idempotent-Replayed", "false")
                .expectBody(Map.class).returnResult().getResponseBody();
        String sameBodyFormattedDifferently = orderBody(restaurant).replace(" ", "").replace("250.50", "250.5");

        api.placeOrder(customer, "key-1", sameBodyFormattedDifferently).expectStatus().isCreated()
                .expectHeader().valueEquals("Idempotent-Replayed", "true")
                .expectBody(Map.class).isEqualTo(first);
        assertThat(orderCount()).isOne();
    }

    @Test
    void reusingAKeyWithAnotherBodyIsAnError() {
        api.placeOrder(customer, "key-1", orderBody(restaurant)).expectStatus().isCreated();
        api.placeOrder(customer, "key-1", orderBody(restaurant).replace("\"quantity\": 2", "\"quantity\": 3"))
                .expectStatus().isEqualTo(422)
                .expectBody().jsonPath("$.error.code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(orderCount()).isOne();
    }

    @Test
    void customersDoNotShareKeys() {
        TestActor other = api.customer();
        String first = bodyId(api.placeOrder(customer, "shared", orderBody(restaurant)));
        String second = bodyId(api.placeOrder(other, "shared", orderBody(restaurant)));
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void simultaneousDuplicatesCreateOneOrder() throws Exception {
        int rounds = 20;
        int threads = 8;
        try (var pool = Executors.newFixedThreadPool(threads)) {
            for (int round = 0; round < rounds; round++) {
                String key = "race-" + round;
                Callable<String> attempt = () -> bodyId(api.placeOrder(customer, key, orderBody(restaurant)));
                Set<String> ids = new HashSet<>();
                for (var result : pool.invokeAll(IntStream.range(0, threads).mapToObj(i -> attempt).toList())) {
                    ids.add(result.get());
                }
                assertThat(ids).as("round %d", round).hasSize(1);
            }
        }
        assertThat(orderCount()).isEqualTo(rounds);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM order_events e JOIN orders o ON o.id = e.order_id WHERE o.customer_id = ?""")
                .param(customer.id()).query(Integer.class).single()).isEqualTo(rounds);
    }

    @Test
    void acceptsCommonAlternativeFieldNames() {
        api.placeOrder(customer, "key-1", """
                {"restaurant_id": "%s", "items": [{"name": "Dosa", "qty": 3, "unit_price": 80}],
                 "drop": {"lat": 17.41, "lng": 78.42}}""".formatted(restaurant.id()))
                .expectStatus().isCreated().expectBody().jsonPath("$.total").isEqualTo(240.0);
    }

    @Test
    void theKeyHeaderIsRequired() {
        api.post("/api/orders", customer.token(), orderBody(restaurant)).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.error.details[0].field").isEqualTo("Idempotency-Key");
        for (String key : List.of(" ", "k".repeat(201))) {
            assertThat(TestApi.statusOf(api.placeOrder(customer, key, orderBody(restaurant)))).isEqualTo(400);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "'quantity': 2 -> 'quantity': 0",
            "'quantity': 2 -> 'quantity': -1",
            "'quantity': 2 -> 'quantity': 1.5",
            "250.50 -> -5",
            "250.50 -> 1.999",
            "250.50 -> null",
            "'Biryani' -> ''",
            "Biryani -> Biry\\u0000ani",
            "17.41 -> 95",
            "'restaurant_id' -> 'other'"})
    void rejectsInvalidOrders(String change) {
        String[] parts = change.replace('\'', '"').split(" -> ");
        api.placeOrder(customer, "key-1", orderBody(restaurant).replace(parts[0], parts[1]))
                .expectStatus().isBadRequest().expectBody().jsonPath("$.error.code").exists();
        assertThat(orderCount()).isZero();
    }

    @Test
    void rejectsAnUnknownRestaurant() {
        api.placeOrder(customer, "key-1", orderBody(new TestActor(UUID.randomUUID(), null)))
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.error.details[0].field").isEqualTo("restaurant_id");
    }

    @Test
    void onlyCustomersPlaceOrders() {
        for (TestActor actor : List.of(restaurant, api.rider())) {
            assertThat(TestApi.statusOf(api.placeOrder(actor, "key-1", orderBody(restaurant)))).isEqualTo(403);
        }
    }

    @Test
    void onlyPeopleInvolvedCanSeeAnOrder() {
        String path = "/api/orders/" + api.placeOrder(customer, restaurant);
        for (String token : List.of(customer.token(), restaurant.token(), api.adminToken())) {
            api.get(path, token).expectStatus().isOk();
        }
        for (TestActor stranger : List.of(api.customer(), api.restaurant(), api.rider())) {
            api.get(path, stranger.token()).expectStatus().isForbidden();
        }
        api.get(path, null).expectStatus().isUnauthorized();
        api.get("/api/orders/" + UUID.randomUUID(), customer.token()).expectStatus().isNotFound()
                .expectBody().jsonPath("$.error.code").isEqualTo("ORDER_NOT_FOUND");
        api.get("/api/orders/not-a-uuid", customer.token()).expectStatus().isBadRequest();
    }

    private static String bodyId(RestTestClient.ResponseSpec response) {
        return response.expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody()
                .get("id").toString();
    }

    private int orderCount() {
        return jdbc.sql("SELECT count(*) FROM orders WHERE customer_id = ?").param(customer.id())
                .query(Integer.class).single();
    }
}
