package com.tomatolive.support.service;

import static com.tomatolive.support.model.DelayReason.NONE;
import static com.tomatolive.support.model.DelayReason.NO_RIDER_AVAILABLE;
import static com.tomatolive.support.model.DelayReason.PAYMENT_PENDING;
import static com.tomatolive.support.model.DelayReason.RESTAURANT_DELAY;
import static com.tomatolive.support.model.DelayReason.RIDER_DELAYED;
import static com.tomatolive.support.model.DelayReason.RIDER_OFFLINE;
import static com.tomatolive.support.model.DelayReason.RIDER_REASSIGNED;
import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.support.model.DelayReason;
import com.tomatolive.support.repository.OrderTimes;
import com.tomatolive.tracking.config.TrackingProperties;
import com.tomatolive.tracking.dto.TrackingUpdate;
import com.tomatolive.tracking.dto.TrackingUpdate.RiderLocation;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DelayClassifierTest {

    private static final Instant START = Instant.parse("2026-12-24T12:00:00Z");
    private static final Integer NEVER = null;

    private final DelayClassifier classifier = new DelayClassifier(new TrackingProperties(25, 1.3,
            Duration.ofMinutes(15), Duration.ofMinutes(5), Duration.ofMinutes(10)));

    @Test
    void beforeTheRider() {
        assertThat(reason(OrderStatus.PLACED, 1, NEVER, NEVER, NEVER, false, 0)).isEqualTo(PAYMENT_PENDING);
        assertThat(reason(OrderStatus.ACCEPTED, 14, NEVER, NEVER, 25, false, 0)).isEqualTo(NONE);
        assertThat(reason(OrderStatus.ACCEPTED, 16, NEVER, NEVER, 26, false, 0)).isEqualTo(RESTAURANT_DELAY);
        assertThat(reason(OrderStatus.READY, 13, 10, NEVER, 28, false, 0)).isEqualTo(NONE);
        assertThat(reason(OrderStatus.READY, 16, 10, NEVER, 31, false, 0)).isEqualTo(NO_RIDER_AVAILABLE);
        assertThat(reason(OrderStatus.READY, 13, 10, NEVER, 28, true, 0)).isEqualTo(RIDER_REASSIGNED);
    }

    @Test
    void withARider() {
        assertThat(reason(OrderStatus.PICKED_UP, 20, 15, 16, 30, false, 5)).isEqualTo(NONE);
        assertThat(reason(OrderStatus.PICKED_UP, 20, 15, 16, 30, false, 61)).isEqualTo(RIDER_OFFLINE);
        assertThat(reason(OrderStatus.PICKED_UP, 50, 45, 46, 60, false, 5)).isEqualTo(RESTAURANT_DELAY);
        assertThat(reason(OrderStatus.READY, 40, 15, 39, 55, false, 5)).isEqualTo(NO_RIDER_AVAILABLE);
        assertThat(reason(OrderStatus.READY, 40, 15, 39, 55, true, 5)).isEqualTo(RIDER_REASSIGNED);
        assertThat(reason(OrderStatus.PICKED_UP, 45, 15, 16, 55, false, 5)).isEqualTo(RIDER_DELAYED);
    }

    @Test
    void finishedOrders() {
        assertThat(delivered(34)).isEqualTo(NONE);
        assertThat(delivered(50)).isEqualTo(RIDER_DELAYED);
        assertThat(reason(OrderStatus.CANCELLED, 50, 15, 16, NEVER, false, 0)).isEqualTo(NONE);
    }

    @Test
    void latenessCountsFromThePromise() {
        var order = update(OrderStatus.PICKED_UP, at(42), 0, at(41));
        assertThat(classifier.lateByMinutes(order, times(15, 16, NEVER, false))).isEqualTo(7);
        assertThat(classifier.lateByMinutes(update(OrderStatus.PICKED_UP, at(35), 0, at(30)),
                times(15, 16, NEVER, false))).isZero();
    }

    private DelayReason delivered(int deliveredAt) {
        return classifier.classify(update(OrderStatus.DELIVERED, null, 0, at(deliveredAt)),
                times(15, 16, deliveredAt, false), at(deliveredAt));
    }

    private DelayReason reason(OrderStatus status, int now, Integer ready, Integer riderFound, Integer eta,
            boolean reassigned, int riderSilentSeconds) {
        TrackingUpdate order = update(status, eta == null ? null : at(eta), riderSilentSeconds, at(now));
        if (riderFound == null) {
            order = new TrackingUpdate(order.orderId(), status, null, null, order.eta(), null, order.promisedAt(),
                    null, order.sentAt());
        }
        return classifier.classify(order, times(ready, riderFound, null, reassigned), at(now));
    }

    private static TrackingUpdate update(OrderStatus status, Instant eta, int silentSeconds, Instant now) {
        return new TrackingUpdate(UUID.randomUUID(), status, UUID.randomUUID(),
                new RiderLocation(17, 78, now.minusSeconds(silentSeconds)), eta, null, at(35), null, now);
    }

    private static OrderTimes times(Integer ready, Integer riderFound, Integer delivered, boolean reassigned) {
        return new OrderTimes(UUID.randomUUID(), START, at(ready), at(riderFound), at(delivered), reassigned);
    }

    private static Instant at(Integer minute) {
        return minute == null ? null : START.plus(Duration.ofMinutes(minute));
    }
}
