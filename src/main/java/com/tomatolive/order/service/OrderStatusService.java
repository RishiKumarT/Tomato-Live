package com.tomatolive.order.service;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.order.dto.OrderResponse;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderEvent;
import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.order.model.OrderStatusChanged;
import com.tomatolive.order.repository.OrderEventRepository;
import com.tomatolive.order.repository.OrderRepository;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderStatusService {

    private final OrderRepository orders;
    private final OrderEventRepository events;
    private final ApplicationEventPublisher publisher;

    OrderStatusService(OrderRepository orders, OrderEventRepository events, ApplicationEventPublisher publisher) {
        this.orders = orders;
        this.events = events;
        this.publisher = publisher;
    }

    @Transactional
    public OrderResponse change(Actor actor, UUID orderId, OrderStatus next, String reason) {
        Order order = OrderService.requireVisible(orders.findForUpdate(orderId), actor);
        if (order.isAcceptanceRepeatedBy(actor, next)) {
            return OrderResponse.of(order);
        }
        OrderRules.check(order.getStatus(), next, actor.role());
        if (next == OrderStatus.CANCELLED) {
            order.cancel(reason);
        } else {
            order.moveTo(next);
        }
        events.save(new OrderEvent(order, actor));
        publisher.publishEvent(new OrderStatusChanged(order));
        return OrderResponse.of(order);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelBySystem(Order order, String reason) {
        order.cancel(reason);
        events.save(OrderEvent.bySystem(order));
        publisher.publishEvent(new OrderStatusChanged(order));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void applyPayment(Order order) {
        if (!order.awaitsPayment()) {
            order.markRefundDue();
            return;
        }
        order.moveTo(OrderStatus.ACCEPTED);
        events.save(OrderEvent.bySystem(order));
        publisher.publishEvent(new OrderStatusChanged(order));
    }
}
