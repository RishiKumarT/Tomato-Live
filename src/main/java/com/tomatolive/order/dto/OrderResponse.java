package com.tomatolive.order.dto;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        UUID customerId,
        UUID restaurantId,
        UUID riderId,
        List<Item> items,
        GeoPoint deliveryLocation,
        String cancelReason,
        boolean refundDue,
        Instant promisedAt,
        Instant createdAt,
        Instant acceptedAt,
        Instant readyAt,
        Instant pickedUpAt,
        Instant deliveredAt,
        Instant cancelledAt) {

    public record Item(String name, int quantity, BigDecimal price) {
    }

    public static OrderResponse of(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotal(),
                order.getCustomerId(),
                order.getRestaurantId(),
                order.getRiderId(),
                order.getItems().stream().map(i -> new Item(i.name(), i.quantity(), i.price())).toList(),
                order.getDeliveryLocation(),
                order.getCancelReason(),
                order.isRefundDue(),
                order.getPromisedAt(),
                order.getCreatedAt(),
                order.getAcceptedAt(),
                order.getReadyAt(),
                order.getPickedUpAt(),
                order.getDeliveredAt(),
                order.getCancelledAt());
    }
}
