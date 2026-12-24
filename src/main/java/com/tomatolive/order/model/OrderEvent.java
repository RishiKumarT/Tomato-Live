package com.tomatolive.order.model;

import com.tomatolive.auth.model.Actor;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_events")
public class OrderEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private UUID orderId;

    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    private UUID actorId;

    private String actorRole;

    private Instant createdAt;

    protected OrderEvent() {
    }

    public OrderEvent(Order order, Actor actor) {
        this(order, actor.id(), actor.role().name());
    }

    private OrderEvent(Order order, UUID actorId, String actorRole) {
        this.orderId = order.getId();
        this.status = order.getStatus();
        this.actorId = actorId;
        this.actorRole = actorRole;
        this.createdAt = Instant.now();
    }

    public static OrderEvent bySystem(Order order) {
        return new OrderEvent(order, null, "SYSTEM");
    }
}
