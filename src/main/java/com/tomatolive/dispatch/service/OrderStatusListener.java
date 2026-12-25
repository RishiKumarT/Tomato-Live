package com.tomatolive.dispatch.service;

import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import com.tomatolive.dispatch.repository.OfferRepository;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderStatusChanged;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class OrderStatusListener {

    private final DispatchQueueRepository queue;
    private final OfferRepository offers;
    private final SlotRelease slotRelease;

    OrderStatusListener(DispatchQueueRepository queue, OfferRepository offers, SlotRelease slotRelease) {
        this.queue = queue;
        this.offers = offers;
        this.slotRelease = slotRelease;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(OrderStatusChanged event) {
        Order order = event.order();
        switch (order.getStatus()) {
            case READY -> queue.add(order.getId(), order.getReadyAt());
            case DELIVERED -> slotRelease.release(order.getRiderId());
            case CANCELLED -> {
                queue.remove(order.getId());
                offers.withdrawPending(order.getId()).ifPresent(slotRelease::release);
                offers.releaseAccepted(order.getId()).ifPresent(slotRelease::release);
            }
            case PLACED, ACCEPTED, PICKED_UP -> { }
        }
    }
}
