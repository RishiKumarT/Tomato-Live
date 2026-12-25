package com.tomatolive.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class DispatchBacklogTest extends DispatchTestBase {

    @Autowired
    DispatchQueueRepository queue;

    @Autowired
    TransactionTemplate transaction;

    @Test
    void ordersNobodyCanTakeDoNotDelayOrdersElsewhere() throws Exception {
        TestApi elsewhere = new TestApi(http);
        TestActor stuckCustomer = elsewhere.customer();
        TestActor stuckRestaurant = elsewhere.restaurant();
        Callable<UUID> placeStuck = () -> elsewhere.readyOrder(stuckCustomer, stuckRestaurant);
        List<UUID> stuck;
        try (var pool = Executors.newFixedThreadPool(8)) {
            stuck = together(pool, Collections.nCopies(200, placeStuck));
        }

        await("every stuck order tried once", () -> jdbc.sql("""
                SELECT count(*) FROM dispatch_queue q JOIN orders o ON o.id = q.order_id
                WHERE o.restaurant_id = ? AND q.run_at <= clock_timestamp()""")
                .param(stuckRestaurant.id()).query(Integer.class).single() == 0);

        TestActor rider = riderAt(1);
        List<Duration> waits = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            UUID order = api.readyOrder(customer, restaurant);
            Instant ready = Instant.now();
            UUID offer = api.awaitOffer(rider, order);
            waits.add(Duration.between(ready, Instant.now()));
            api.accept(rider, offer).expectStatus().isOk();
            api.setStatus(order, rider.token(), "PICKED_UP").expectStatus().isOk();
            api.setStatus(order, rider.token(), "DELIVERED").expectStatus().isOk();
        }

        stuck.forEach(order -> elsewhere.setStatus(order, stuckRestaurant.token(), "CANCELLED").expectStatus().isOk());
        Collections.sort(waits);
        assertThat(waits.get(waits.size() / 2)).as("typical wait of %s", waits).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void aFreedSlotGoesToTheOldestOrderNearby() {
        TestActor rider = riderAt(1);
        UUID first = api.readyOrder(customer, restaurant);
        UUID second = api.readyOrder(customer, restaurant);
        api.assign(rider, first);
        api.assign(rider, second);
        UUID older = api.readyOrder(customer, restaurant);
        UUID newer = api.readyOrder(customer, restaurant);
        dispatch.dispatch(older);
        dispatch.dispatch(newer);
        await("both orders waiting", () -> jdbc.sql("""
                SELECT count(*) FROM dispatch_queue
                WHERE order_id IN (?, ?) AND run_at > clock_timestamp() + interval '1 second'""")
                .params(older, newer).query(Integer.class).single() == 2);

        api.setStatus(first, rider.token(), "PICKED_UP").expectStatus().isOk();
        api.setStatus(first, rider.token(), "DELIVERED").expectStatus().isOk();
        api.awaitOffer(rider, older);
        assertThat(api.offersByOrder(rider)).containsOnlyKeys(older);
    }

    @Test
    void aSlotFreedDuringAFailedAttemptIsNotMissed() {
        UUID order = api.readyOrder(customer, restaurant);
        Boolean stillDue = transaction.execute(tx -> {
            makeDue(order);
            queue.retryLater(order);
            return jdbc.sql("SELECT run_at <= clock_timestamp() FROM dispatch_queue WHERE order_id = ?")
                    .param(order).query(Boolean.class).single();
        });
        assertThat(stillDue).isTrue();
    }
}
