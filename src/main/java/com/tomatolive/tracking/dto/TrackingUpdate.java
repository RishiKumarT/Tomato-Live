package com.tomatolive.tracking.dto;

import com.tomatolive.order.model.OrderStatus;
import java.time.Instant;
import java.util.UUID;

public record TrackingUpdate(
        UUID orderId,
        OrderStatus status,
        UUID riderId,
        RiderLocation riderLocation,
        Instant eta,
        Long etaMinutes,
        Instant promisedAt,
        String cancelReason,
        Instant sentAt) {

    public record RiderLocation(double lat, double lng, Instant updatedAt) {
    }
}
