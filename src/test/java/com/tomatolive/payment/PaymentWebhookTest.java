package com.tomatolive.payment;

import static com.tomatolive.TestApi.outcomeOf;
import static com.tomatolive.TestApi.paymentBody;
import static com.tomatolive.TestApi.statusOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import com.tomatolive.order.service.UnpaidOrderJob;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
class PaymentWebhookTest {

    private static final int ROUNDS = 20;

    @Autowired
    RestTestClient http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    UnpaidOrderJob unpaidOrders;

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
    void paymentAcceptsTheOrderAndTheSystemIsRecorded() {
        UUID order = api.placeOrder(customer, restaurant);
        api.webhook(paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL)).expectStatus().isOk()
                .expectBody().jsonPath("$.outcome").isEqualTo("ACCEPTED");
        api.get("/api/orders/" + order, customer.token()).expectBody()
                .jsonPath("$.status").isEqualTo("ACCEPTED")
                .jsonPath("$.accepted_at").isNotEmpty()
                .jsonPath("$.refund_due").isEqualTo(false);
        assertThat(systemEvents(order, "ACCEPTED")).isOne();
    }

    @Test
    void forgedAndStaleEventsChangeNothing() {
        UUID order = api.placeOrder(customer, restaurant);
        String body = paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL);
        long now = Instant.now().getEpochSecond();

        api.webhook(body, null).expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.error.code").isEqualTo("INVALID_SIGNATURE");
        api.webhook(body, TestApi.sign("wrong-secret", now, body)).expectStatus().isUnauthorized();
        api.webhook(body.replace("561.00", "1.00"), TestApi.sign(now, body)).expectStatus().isUnauthorized();
        api.webhook(body, TestApi.sign(now - 600, body)).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.error.code").isEqualTo("STALE_TIMESTAMP");

        assertThat(status(order)).isEqualTo("PLACED");
        assertThat(paymentsFor(order)).isZero();
    }

    @Test
    void theSignatureCoversTheExactBytesSent() {
        UUID order = api.placeOrder(customer, restaurant);
        api.webhook("""
                { "data" : {"amount": 561, "order_id": "%s", "note": "caf\u00e9 \u20b9"},
                  "type":"payment.succeeded",   "id":"evt-%s", "livemode": false }""".formatted(order, order))
                .expectStatus().isOk().expectBody().jsonPath("$.outcome").isEqualTo("ACCEPTED");
    }

    @Test
    void theContentTypeDoesNotAffectTheSignature() {
        UUID order = api.placeOrder(customer, restaurant);
        String body = paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL);
        http.post().uri("/api/payments/webhook").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header("X-Signature", TestApi.sign(Instant.now().getEpochSecond(), body))
                .body(body.getBytes(StandardCharsets.UTF_8)).exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.outcome").isEqualTo("ACCEPTED");
    }

    @Test
    void anIdTheDatabaseCannotStoreIsABadRequest() {
        UUID order = api.placeOrder(customer, restaurant);
        api.webhook(paymentBody("evt\\u0000", order, TestApi.ORDER_TOTAL)).expectStatus().isBadRequest();
        assertThat(status(order)).isEqualTo("PLACED");
    }

    @Test
    void aReplayIsAcknowledgedAndChangesNothing() {
        UUID order = api.placeOrder(customer, restaurant);
        String body = paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL);
        assertThat(outcomeOf(api.webhook(body))).isEqualTo("ACCEPTED");
        api.setStatus(order, restaurant.token(), "READY").expectStatus().isOk();
        assertThat(outcomeOf(api.webhook(body))).isEqualTo("DUPLICATE");
        assertThat(status(order)).isEqualTo("READY");
        assertThat(refundDue(order)).isFalse();
        assertThat(paymentsFor(order)).isOne();
    }

    @Test
    void aWrongAmountIsRejectedAndACorrectRetryWithTheSameIdWorks() {
        UUID order = api.placeOrder(customer, restaurant);
        for (String amount : List.of("560.99", "561.00000000000000001", "0", "-561", "1e400")) {
            api.webhook(paymentBody("evt-" + order, order, amount)).expectStatus().isEqualTo(422)
                    .expectBody().jsonPath("$.error.code").isEqualTo("AMOUNT_MISMATCH");
        }
        assertThat(status(order)).isEqualTo("PLACED");
        assertThat(outcomeOf(api.webhook(paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL))))
                .isEqualTo("ACCEPTED");
    }

    @Test
    void unknownOrdersAreNotFoundAndUnknownTypesAreIgnored() {
        UUID unknown = UUID.randomUUID();
        api.webhook(paymentBody("evt-" + unknown, unknown, "10")).expectStatus().isNotFound()
                .expectBody().jsonPath("$.error.code").isEqualTo("ORDER_NOT_FOUND");
        api.webhook("""
                {"id": "evt-x", "type": "payment.refunded", "data": "anything"}""").expectStatus().isOk()
                .expectBody().jsonPath("$.outcome").isEqualTo("IGNORED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not json", "[]", "null", "{}", "{\"type\": 5}",
            "{\"type\": \"payment.succeeded\"}",
            "{\"type\": \"payment.succeeded\", \"id\": \"evt\"}",
            "{\"type\": \"payment.succeeded\", \"id\": \" \", \"data\": {}}",
            "{\"type\": \"payment.succeeded\", \"id\": \"evt\", \"data\": {\"amount\": 1}}",
            "{\"type\": \"payment.succeeded\", \"id\": \"evt\", \"data\": {\"order_id\": \"x\", \"amount\": 1}}"})
    void malformedEventsAreBadRequests(String body) {
        api.webhook(body).expectStatus().isBadRequest().expectBody().jsonPath("$.error.code").exists();
    }

    @Test
    void aSecondPaymentAndACancelledOrderAreMarkedForRefund() {
        UUID paidTwice = api.acceptedOrder(customer, restaurant);
        assertThat(outcomeOf(api.webhook(paymentBody("second-" + paidTwice, paidTwice, TestApi.ORDER_TOTAL))))
                .isEqualTo("REFUND_DUE");
        assertThat(status(paidTwice)).isEqualTo("ACCEPTED");
        assertThat(refundDue(paidTwice)).isTrue();

        UUID cancelledFirst = api.placeOrder(customer, restaurant);
        api.setStatus(cancelledFirst, customer.token(), "CANCELLED").expectStatus().isOk()
                .expectBody().jsonPath("$.refund_due").isEqualTo(false);
        assertThat(outcomeOf(api.webhook(paymentBody("evt-" + cancelledFirst, cancelledFirst, TestApi.ORDER_TOTAL))))
                .isEqualTo("REFUND_DUE");
        assertThat(status(cancelledFirst)).isEqualTo("CANCELLED");
        assertThat(refundDue(cancelledFirst)).isTrue();

        UUID cancelledAfterPaying = api.acceptedOrder(customer, restaurant);
        api.setStatus(cancelledAfterPaying, customer.token(), "CANCELLED").expectStatus().isOk()
                .expectBody().jsonPath("$.refund_due").isEqualTo(true);
    }

    @Test
    void onlyOldUnpaidOrdersAreCancelledBySystem() {
        UUID old = api.placeOrder(customer, restaurant);
        UUID recent = api.placeOrder(customer, restaurant);
        UUID paid = api.acceptedOrder(customer, restaurant);
        age(old, 16);
        age(recent, 14);
        age(paid, 16);

        unpaidOrders.cancelUnpaidOrders();

        assertThat(status(old)).isEqualTo("CANCELLED");
        assertThat(systemEvents(old, "CANCELLED")).isOne();
        assertThat(refundDue(old)).isFalse();
        assertThat(status(recent)).isEqualTo("PLACED");
        assertThat(status(paid)).isEqualTo("ACCEPTED");
    }

    @Test
    void theSameEventSentEightTimesAtOnceIsAppliedOnce() throws Exception {
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = api.placeOrder(customer, restaurant);
                String body = paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL);
                Callable<String> send = () -> outcomeOf(api.webhook(body));
                List<String> outcomes = together(pool, Collections.nCopies(8, send));
                assertThat(outcomes).as("round %d", round).containsOnlyOnce("ACCEPTED")
                        .allMatch(outcome -> outcome.equals("ACCEPTED") || outcome.equals("DUPLICATE"));
                assertThat(refundDue(order)).isFalse();
                assertThat(systemEvents(order, "ACCEPTED")).isOne();
            }
        }
    }

    @Test
    void twoDifferentPaymentsAtOnceAcceptOnceAndRefundOnce() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = api.placeOrder(customer, restaurant);
                List<String> outcomes = together(pool, List.of(
                        () -> outcomeOf(api.webhook(paymentBody("a-" + order, order, TestApi.ORDER_TOTAL))),
                        () -> outcomeOf(api.webhook(paymentBody("b-" + order, order, TestApi.ORDER_TOTAL)))));
                assertThat(outcomes).as("round %d", round).containsExactlyInAnyOrder("ACCEPTED", "REFUND_DUE");
            }
        }
    }

    @Test
    void payingWhileTheCustomerCancelsAlwaysEndsInARefund() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = api.placeOrder(customer, restaurant);
                List<Integer> results = together(pool, List.of(
                        () -> statusOf(api.webhook(paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL))),
                        () -> statusOf(api.setStatus(order, customer.token(), "CANCELLED"))));
                assertThat(results).as("round %d", round).containsOnly(200);
                assertThat(status(order)).isEqualTo("CANCELLED");
                assertThat(refundDue(order)).isTrue();
            }
        }
    }

    @Test
    void payingWhileTheOrderTimesOutNeverLosesTheMoney() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = api.placeOrder(customer, restaurant);
                age(order, 16);
                List<String> results = together(pool, List.of(
                        () -> outcomeOf(api.webhook(paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL))),
                        () -> {
                            unpaidOrders.cancelUnpaidOrders();
                            return "done";
                        }));
                boolean accepted = results.getFirst().equals("ACCEPTED");
                assertThat(status(order)).as("round %d", round).isEqualTo(accepted ? "ACCEPTED" : "CANCELLED");
                assertThat(refundDue(order)).isEqualTo(!accepted);
            }
        }
    }

    private static <T> List<T> together(ExecutorService pool, List<Callable<T>> calls) throws Exception {
        return pool.invokeAll(calls).stream().map(future -> future.resultNow()).toList();
    }

    private void age(UUID order, int minutes) {
        jdbc.sql("UPDATE orders SET created_at = now() - make_interval(mins => ?) WHERE id = ?")
                .params(minutes, order).update();
    }

    private String status(UUID order) {
        return jdbc.sql("SELECT status FROM orders WHERE id = ?").param(order).query(String.class).single();
    }

    private boolean refundDue(UUID order) {
        return jdbc.sql("SELECT refund_due FROM orders WHERE id = ?").param(order).query(Boolean.class).single();
    }

    private int paymentsFor(UUID order) {
        return jdbc.sql("SELECT count(*) FROM payment_events WHERE order_id = ?").param(order)
                .query(Integer.class).single();
    }

    private int systemEvents(UUID order, String status) {
        return jdbc.sql("""
                SELECT count(*) FROM order_events
                WHERE order_id = ? AND status = ? AND actor_role = 'SYSTEM' AND actor_id IS NULL""")
                .params(order, status).query(Integer.class).single();
    }
}
