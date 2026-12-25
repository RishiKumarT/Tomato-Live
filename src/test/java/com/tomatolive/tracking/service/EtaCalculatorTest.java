package com.tomatolive.tracking.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.tracking.config.TrackingProperties;
import com.tomatolive.tracking.repository.OrderFacts;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EtaCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");
    private static final double SECONDS_PER_KM = 1.3 / 25 * 3600;
    private static final UUID RIDER = UUID.randomUUID();

    private final EtaCalculator eta = new EtaCalculator(new TrackingProperties(25, 1.3,
            Duration.ofMinutes(15), Duration.ofMinutes(5), Duration.ofMinutes(10)));

    @Test
    void anAcceptedOrderNeedsPreparationThenDelivery() {
        assertSeconds(order(OrderStatus.ACCEPTED, null, NOW.minusSeconds(300)), null, 600 + 4 * SECONDS_PER_KM);
        assertSeconds(order(OrderStatus.ACCEPTED, null, NOW.minusSeconds(3600)), null, 4 * SECONDS_PER_KM);
    }

    @Test
    void aReadyOrderCoversBothLegsOnceARiderIsAssigned() {
        assertSeconds(order(OrderStatus.READY, null, NOW), null, 300 + 4 * SECONDS_PER_KM);
        assertSeconds(order(OrderStatus.READY, RIDER, NOW), km(-2), 6 * SECONDS_PER_KM);
        assertSeconds(order(OrderStatus.READY, RIDER, NOW), null, 300 + 4 * SECONDS_PER_KM);
    }

    @Test
    void aPickedUpOrderOnlyHasTheLastLegAndItShrinks() {
        assertSeconds(order(OrderStatus.PICKED_UP, RIDER, NOW), km(0), 4 * SECONDS_PER_KM);
        assertSeconds(order(OrderStatus.PICKED_UP, RIDER, NOW), km(3), SECONDS_PER_KM);
        assertSeconds(order(OrderStatus.PICKED_UP, RIDER, NOW), null, 4 * SECONDS_PER_KM);
    }

    @Test
    void theRidersEarlierStopsComeFirst() {
        assertSeconds(order(OrderStatus.PICKED_UP, RIDER, NOW, km(-1)), km(0), 6 * SECONDS_PER_KM);
    }

    @Test
    void unpaidAndFinishedOrdersHaveNoEta() {
        for (OrderStatus status : List.of(OrderStatus.PLACED, OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
            assertThat(eta.eta(order(status, null, null), null, NOW)).isNull();
        }
    }

    @Test
    void thePromiseIsPreparationDeliveryAndAMargin() {
        assertThat(Duration.between(NOW, eta.promise(km(0), km(4), NOW)).toSeconds())
                .isBetween(1500 + 745L, 1500 + 753L);
    }

    private void assertSeconds(OrderFacts order, GeoPoint rider, double expected) {
        long seconds = Duration.between(NOW, eta.eta(order, rider, NOW)).toSeconds();
        assertThat((double) seconds).isBetween(expected - 4, expected + 4);
    }

    private static OrderFacts order(OrderStatus status, UUID rider, Instant acceptedAt, GeoPoint... earlierStops) {
        return new OrderFacts(UUID.randomUUID(), UUID.randomUUID(), status, rider, km(0), km(4), acceptedAt, null,
                null, List.of(earlierStops));
    }

    private static GeoPoint km(double north) {
        return new GeoPoint(17.4 + north / 111.2, 78.4);
    }
}
