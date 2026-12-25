package com.tomatolive.tracking.service;

import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.order.model.OrderStatusChanged;
import com.tomatolive.tracking.repository.OrderFacts;
import com.tomatolive.tracking.repository.OrderFactsRepository;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class DeliveryPromise {

    private final OrderFactsRepository facts;
    private final EtaCalculator eta;

    DeliveryPromise(OrderFactsRepository facts, EtaCalculator eta) {
        this.facts = facts;
        this.eta = eta;
    }

    @EventListener
    void on(OrderStatusChanged event) {
        Order order = event.order();
        if (order.getStatus() == OrderStatus.ACCEPTED) {
            OrderFacts found = facts.find(List.of(order.getId())).getFirst();
            order.promiseDeliveryBy(eta.promise(found.restaurant(), found.destination(), order.getAcceptedAt()));
        }
    }
}
