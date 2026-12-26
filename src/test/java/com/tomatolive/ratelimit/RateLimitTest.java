package com.tomatolive.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
@TestPropertySource(properties = {
        "app.rate-limit.login.burst=3", "app.rate-limit.login.per-minute=1",
        "app.rate-limit.user.burst=10", "app.rate-limit.user.per-minute=60",
        "app.rate-limit.support.burst=2", "app.rate-limit.support.per-minute=1"
})
class RateLimitTest {

    @Autowired
    RestTestClient http;

    @Autowired
    StringRedisTemplate redis;

    TestApi api;

    @BeforeEach
    void createApi() {
        redis.delete(redis.keys("limit:*"));
        api = new TestApi(http);
    }

    @Test
    void loginsAreLimitedPerAddress() {
        for (int i = 0; i < 3; i++) {
            login().expectStatus().isUnauthorized();
        }
        login().expectStatus().isEqualTo(429)
                .expectHeader().valueMatches("Retry-After", "[1-9][0-9]?")
                .expectBody().jsonPath("$.error.code").isEqualTo("RATE_LIMITED")
                .jsonPath("$.error.request_id").isNotEmpty();
    }

    @Test
    void parallelRequestsCannotPassTheLimitAndOneUserDoesNotAffectAnother() throws Exception {
        TestActor busy = api.rider();
        TestActor calm = api.rider();
        Callable<Integer> call = () -> offers(busy);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Integer> statuses = pool.invokeAll(Collections.nCopies(40, call)).stream()
                    .map(future -> future.resultNow()).toList();
            assertThat(Collections.frequency(statuses, 200)).isBetween(10, 12);
            assertThat(statuses).containsOnly(200, 429);
        }
        assertThat(offers(calm)).isEqualTo(200);
    }

    @Test
    void aLimitedUserMayContinueAfterTheWait() throws Exception {
        TestActor rider = api.rider();
        while (offers(rider) == 200) {
            assertThat(redis.hasKey("limit:user:" + rider.id())).isTrue();
        }
        Instant deadline = Instant.now().plusSeconds(10);
        while (offers(rider) != 200) {
            assertThat(Instant.now()).isBefore(deadline);
            Thread.sleep(200);
        }
    }

    @Test
    void supportQuestionsHaveTheirOwnLimit() {
        TestActor customer = api.customer();
        api.placeOrder(customer, api.restaurant());
        for (int i = 0; i < 2; i++) {
            ask(customer).expectStatus().isOk();
        }
        ask(customer).expectStatus().isEqualTo(429);
        api.get("/api/orders/" + UUID.randomUUID(), customer.token()).expectStatus().isNotFound();
    }

    @Test
    void theWebhookAndTheEvalHookAreNotLimited() {
        IntStream.range(0, 15).forEach(i -> api.webhook("{}").expectStatus().isBadRequest());
        IntStream.range(0, 15).forEach(i -> api.customer());
    }

    private RestTestClient.ResponseSpec login() {
        return api.post("/api/auth/login", null, "{\"email\": \"nobody@test.local\", \"password\": \"wrong-password\"}");
    }

    private RestTestClient.ResponseSpec ask(TestActor customer) {
        return api.post("/api/support/ask", customer.token(), "{\"question\": \"Where is my order?\"}");
    }

    private int offers(TestActor rider) {
        return api.get("/api/riders/" + rider.id() + "/offers", rider.token())
                .returnResult(Void.class).getStatus().value();
    }
}
