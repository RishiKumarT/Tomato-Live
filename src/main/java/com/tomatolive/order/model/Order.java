package com.tomatolive.order.model;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.auth.model.Role;
import com.tomatolive.common.GeoPoint;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID customerId;
    private UUID restaurantId;
    private UUID riderId;

    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    private BigDecimal total;
    private double deliveryLat;
    private double deliveryLng;
    private String idempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    private String requestHash;

    private String cancelReason;
    private boolean refundDue;

    private Instant createdAt;
    private Instant acceptedAt;
    private Instant readyAt;
    private Instant pickedUpAt;
    private Instant deliveredAt;
    private Instant cancelledAt;
    private Instant promisedAt;

    @ElementCollection
    @CollectionTable(name = "order_items", joinColumns = @JoinColumn(name = "order_id"))
    @OrderColumn(name = "position")
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {
    }

    public Order(UUID customerId, UUID restaurantId, GeoPoint delivery, List<OrderItem> items, String idempotencyKey,
            String requestHash) {
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.deliveryLat = delivery.lat();
        this.deliveryLng = delivery.lng();
        this.items.addAll(items);
        this.total = items.stream().map(OrderItem::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.status = OrderStatus.PLACED;
        this.createdAt = now();
    }

    public boolean involves(Actor actor) {
        return switch (actor.role()) {
            case CUSTOMER -> actor.id().equals(customerId);
            case RESTAURANT -> actor.id().equals(restaurantId);
            case RIDER -> actor.id().equals(riderId);
            case ADMIN -> true;
        };
    }

    public boolean isAcceptanceRepeatedBy(Actor actor, OrderStatus requested) {
        return actor.role() == Role.RESTAURANT && requested == OrderStatus.ACCEPTED && status == OrderStatus.ACCEPTED;
    }

    public void moveTo(OrderStatus next) {
        status = next;
        switch (next) {
            case PLACED -> throw new IllegalArgumentException("An order is only PLACED when it is created");
            case ACCEPTED -> acceptedAt = now();
            case READY -> readyAt = now();
            case PICKED_UP -> pickedUpAt = now();
            case DELIVERED -> deliveredAt = now();
            case CANCELLED -> cancelledAt = now();
        }
    }

    public void cancel(String reason) {
        moveTo(OrderStatus.CANCELLED);
        cancelReason = reason;
        refundDue = refundDue || acceptedAt != null;
    }

    public void promiseDeliveryBy(Instant time) {
        promisedAt = time.truncatedTo(ChronoUnit.SECONDS);
    }

    public Instant getPromisedAt() {
        return promisedAt;
    }

    public boolean awaitsRider() {
        return status == OrderStatus.READY && riderId == null;
    }

    public boolean isWaitingForPickupBy(UUID rider) {
        return status == OrderStatus.READY && rider.equals(riderId);
    }

    public void assignRider(UUID rider) {
        riderId = rider;
    }

    public void unassignRider() {
        riderId = null;
    }

    public boolean awaitsPayment() {
        return status == OrderStatus.PLACED;
    }

    public void markRefundDue() {
        refundDue = true;
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getRestaurantId() {
        return restaurantId;
    }

    public UUID getRiderId() {
        return riderId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public GeoPoint getDeliveryLocation() {
        return new GeoPoint(deliveryLat, deliveryLng);
    }

    public String getRequestHash() {
        return requestHash;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public boolean isRefundDue() {
        return refundDue;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getReadyAt() {
        return readyAt;
    }

    public Instant getPickedUpAt() {
        return pickedUpAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public List<OrderItem> getItems() {
        return items;
    }
}
