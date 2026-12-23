package com.tomatolive.order;

import static com.tomatolive.TestApi.statusOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
class OrderStatusTest {

    private static final int ROUNDS = 20;

    @Autowired
    RestTestClient http;

    @Autowired
    JdbcClient jdbc;

    TestApi api;
    TestActor customer;
    TestActor restaurant;
    TestActor rider;

    @BeforeEach
    void createActors() {
        api = new TestApi(http);
        customer = api.customer();
        restaurant = api.restaurant();
        rider = api.rider();
    }

    @Test
    void movesThroughTheWholeLifecycleAndRecordsWhoDidIt() {
        UUID order = acceptedOrder();
        api.setStatus(order, restaurant.token(), "ACCEPTED").expectStatus().isOk();
        api.setStatus(order, restaurant.token(), "READY").expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("READY").jsonPath("$.ready_at").isNotEmpty();
        api.setStatus(order, rider.token(), "PICKED_UP").expectStatus().isForbidden();
        assignRider(order);
        api.setStatus(order, rider.token(), "PICKED_UP").expectStatus().isOk();
        api.setStatus(order, rider.token(), "DELIVERED").expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("DELIVERED");

        assertThat(jdbc.sql("SELECT status || ' ' || actor_role FROM order_events WHERE order_id = ? ORDER BY id")
                .param(order).query(String.class).list())
                .containsExactly("PLACED CUSTOMER", "READY RESTAURANT", "PICKED_UP RIDER", "DELIVERED RIDER");
    }

    @Test
    void rejectsSkippedRepeatedAndUnpaidSteps() {
        UUID unpaid = api.placeOrder(customer, restaurant);
        api.setStatus(unpaid, restaurant.token(), "READY").expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.error.code").isEqualTo("ILLEGAL_TRANSITION");
        api.setStatus(unpaid, restaurant.token(), "ACCEPTED").expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.error.code").isEqualTo("PAYMENT_REQUIRED");

        UUID ready = acceptedOrder();
        api.setStatus(ready, restaurant.token(), "READY").expectStatus().isOk();
        api.setStatus(ready, restaurant.token(), "READY").expectStatus().isEqualTo(409);
        api.setStatus(ready, restaurant.token(), "ACCEPTED").expectStatus().isEqualTo(409);
        api.setStatus(ready, customer.token(), "CANCELLED").expectStatus().isEqualTo(409);
        api.setStatus(ready, restaurant.token(), "COOKING").expectStatus().isBadRequest();
        api.post("/api/orders/" + ready + "/status", restaurant.token(), "{}").expectStatus().isBadRequest();
    }

    @Test
    void cancellationKeepsTheReasonAndIsFinal() {
        UUID order = api.placeOrder(customer, restaurant);
        api.post("/api/orders/" + order + "/status", customer.token(), """
                {"status": "CANCELLED", "reason": "Ordered by mistake"}""").expectStatus().isOk()
                .expectBody().jsonPath("$.cancel_reason").isEqualTo("Ordered by mistake");
        api.setStatus(order, api.adminToken(), "CANCELLED").expectStatus().isEqualTo(409);
    }

    @Test
    void strangersCannotChangeAnOrder() {
        UUID order = acceptedOrder();
        api.setStatus(order, api.restaurant().token(), "READY").expectStatus().isForbidden();
        api.setStatus(order, api.customer().token(), "CANCELLED").expectStatus().isForbidden();
        api.setStatus(order, null, "CANCELLED").expectStatus().isUnauthorized();
        api.setStatus(UUID.randomUUID(), restaurant.token(), "READY").expectStatus().isNotFound();
        assertThat(statusInDatabase(order)).isEqualTo("ACCEPTED");
    }

    @Test
    void readyAndCustomerCancelNeverBothSucceed() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = acceptedOrder();
                List<Integer> results = together(pool, List.of(
                        () -> statusOf(api.setStatus(order, restaurant.token(), "READY")),
                        () -> statusOf(api.setStatus(order, customer.token(), "CANCELLED"))));
                assertThat(results).as("round %d", round).containsExactlyInAnyOrder(200, 409);
                assertThat(statusInDatabase(order)).isEqualTo(results.getFirst() == 200 ? "READY" : "CANCELLED");
            }
        }
    }

    @Test
    void aRepeatedPickupSucceedsOnce() throws Exception {
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = acceptedOrder();
                api.setStatus(order, restaurant.token(), "READY").expectStatus().isOk();
                assignRider(order);
                Callable<Integer> pickup = () -> statusOf(api.setStatus(order, rider.token(), "PICKED_UP"));
                List<Integer> results = together(pool, IntStream.range(0, 8).mapToObj(i -> pickup).toList());
                assertThat(results).as("round %d", round).containsOnlyOnce(200).allMatch(s -> s == 200 || s == 409);
                assertThat(jdbc.sql("SELECT count(*) FROM order_events WHERE order_id = ? AND status = 'PICKED_UP'")
                        .param(order).query(Integer.class).single()).isOne();
            }
        }
    }

    private static List<Integer> together(ExecutorService pool, List<Callable<Integer>> calls) throws Exception {
        return pool.invokeAll(calls).stream().map(future -> future.resultNow()).toList();
    }

    private UUID acceptedOrder() {
        UUID order = api.placeOrder(customer, restaurant);
        jdbc.sql("UPDATE orders SET status = 'ACCEPTED', accepted_at = now() WHERE id = ?").param(order).update();
        return order;
    }

    private void assignRider(UUID order) {
        jdbc.sql("UPDATE orders SET rider_id = ? WHERE id = ?").params(rider.id(), order).update();
    }

    private String statusInDatabase(UUID order) {
        return jdbc.sql("SELECT status FROM orders WHERE id = ?").param(order).query(String.class).single();
    }
}
