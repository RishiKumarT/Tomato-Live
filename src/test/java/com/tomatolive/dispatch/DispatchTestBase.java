package com.tomatolive.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import com.tomatolive.common.GeoPoint;
import com.tomatolive.dispatch.service.DispatchService;
import com.tomatolive.location.repository.RiderLocationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
abstract class DispatchTestBase {

    @Autowired
    RestTestClient http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DispatchService dispatch;

    @Autowired
    RiderLocationRepository locations;

    TestApi api;
    TestActor customer;
    TestActor restaurant;

    @BeforeEach
    void createActors() {
        api = new TestApi(http);
        customer = api.customer();
        restaurant = api.restaurant();
    }

    @AfterEach
    void noOrderHasTwoRidersAndNoRiderIsOverCapacity() {
        assertThat(jdbc.sql("""
                SELECT r.user_id::text FROM riders r
                WHERE r.active_load > r.capacity OR r.active_load <> (
                    SELECT count(*) FROM offers f JOIN orders o ON o.id = f.order_id
                    WHERE f.rider_id = r.user_id AND (f.status = 'PENDING'
                        OR f.status = 'ACCEPTED' AND o.status IN ('READY', 'PICKED_UP')))""")
                .query(String.class).list()).as("riders whose load is wrong").isEmpty();
        assertThat(jdbc.sql("""
                SELECT o.id::text FROM orders o
                LEFT JOIN offers f ON f.order_id = o.id AND f.status = 'ACCEPTED'
                WHERE o.status IN ('READY', 'PICKED_UP', 'DELIVERED') AND o.rider_id IS DISTINCT FROM f.rider_id""")
                .query(String.class).list()).as("orders whose rider did not accept").isEmpty();
        assertThat(jdbc.sql("""
                SELECT o.id::text FROM orders o LEFT JOIN dispatch_queue q ON q.order_id = o.id
                WHERE (o.status = 'READY' AND o.rider_id IS NULL) <> (q.order_id IS NOT NULL)""")
                .query(String.class).list()).as("orders lost from the queue or left in it").isEmpty();
    }

    TestActor riderAt(double km) {
        TestActor rider = api.rider();
        GeoPoint kitchen = restaurantLocation();
        locations.record(rider.id(), kitchen.lat() + km / 111.2, kitchen.lng(), null);
        return rider;
    }

    GeoPoint restaurantLocation() {
        return jdbc.sql("SELECT lat, lng FROM restaurants WHERE user_id = ?").param(restaurant.id())
                .query((row, n) -> new GeoPoint(row.getDouble(1), row.getDouble(2))).single();
    }

    void expireOffers(UUID order) {
        jdbc.sql("UPDATE offers SET expires_at = clock_timestamp() WHERE order_id = ? AND status = 'PENDING'")
                .param(order).update();
    }

    void makeDue(UUID order) {
        jdbc.sql("UPDATE dispatch_queue SET run_at = clock_timestamp() WHERE order_id = ?").param(order).update();
    }

    int load(TestActor rider) {
        return jdbc.sql("SELECT active_load FROM riders WHERE user_id = ?").param(rider.id())
                .query(Integer.class).single();
    }

    UUID riderOf(UUID order) {
        return jdbc.sql("SELECT rider_id FROM orders WHERE id = ?").param(order)
                .query((row, n) -> row.getObject(1, UUID.class)).list().getFirst();
    }

    List<String> offerStatuses(UUID order) {
        return jdbc.sql("SELECT status FROM offers WHERE order_id = ? ORDER BY created_at").param(order)
                .query(String.class).list();
    }

    static void await(String what, BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(45));
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as(what).isBefore(deadline);
            LockSupport.parkNanos(20_000_000);
        }
    }

    static <T> List<T> together(ExecutorService pool, List<Callable<T>> calls) throws Exception {
        return pool.invokeAll(calls).stream().map(future -> future.resultNow()).toList();
    }
}
