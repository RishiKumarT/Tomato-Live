package com.tomatolive.tracking.repository;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.order.model.OrderStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderFacts(
        UUID id,
        UUID customerId,
        OrderStatus status,
        UUID riderId,
        GeoPoint restaurant,
        GeoPoint destination,
        Instant acceptedAt,
        Instant promisedAt,
        String cancelReason,
        List<GeoPoint> earlierStops) {

    public boolean isFinal() {
        return status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED;
    }

    OrderFacts after(List<GeoPoint> stops) {
        return new OrderFacts(id, customerId, status, riderId, restaurant, destination, acceptedAt, promisedAt,
                cancelReason, stops);
    }
}
