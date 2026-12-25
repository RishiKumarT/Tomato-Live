package com.tomatolive.dispatch.service;

import com.tomatolive.common.ApiException;
import com.tomatolive.dispatch.dto.AcceptResponse;
import com.tomatolive.dispatch.dto.OffersResponse;
import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import com.tomatolive.dispatch.repository.OfferRepository;
import com.tomatolive.dispatch.repository.OfferRepository.OfferRow;
import com.tomatolive.dispatch.repository.OfferRepository.OfferStatus;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderRiderChanged;
import com.tomatolive.order.repository.OrderRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OfferService {

    private static final Logger log = LoggerFactory.getLogger(OfferService.class);

    private final OrderRepository orders;
    private final OfferRepository offers;
    private final DispatchQueueRepository queue;
    private final SlotRelease slotRelease;
    private final ApplicationEventPublisher publisher;

    OfferService(OrderRepository orders, OfferRepository offers, DispatchQueueRepository queue,
            SlotRelease slotRelease, ApplicationEventPublisher publisher) {
        this.orders = orders;
        this.offers = offers;
        this.queue = queue;
        this.slotRelease = slotRelease;
        this.publisher = publisher;
    }

    public OffersResponse openFor(UUID rider) {
        return new OffersResponse(offers.openFor(rider));
    }

    @Transactional
    public AcceptResponse accept(UUID rider, UUID offerId) {
        UUID orderId = requireOwn(offerId, rider).orderId();
        Order order = orders.findForUpdate(orderId).orElseThrow();
        OfferRow offer = requireOwn(offerId, rider);
        if (offer.status() == OfferStatus.PENDING && !offer.overdue()) {
            offers.accept(offerId);
            order.assignRider(rider);
            queue.remove(orderId);
            publisher.publishEvent(new OrderRiderChanged(order));
            log.info("Order {} accepted by rider {}", orderId, rider);
        } else if (offer.status() != OfferStatus.ACCEPTED) {
            throw new ApiException(HttpStatus.CONFLICT, "OFFER_NOT_AVAILABLE",
                    "This offer has expired or was withdrawn");
        }
        return new AcceptResponse(offerId, orderId, OfferStatus.ACCEPTED.name());
    }

    @Transactional
    public void reassign(UUID orderId, UUID silentRider) {
        Order order = orders.findForUpdate(orderId).orElseThrow();
        if (!order.isWaitingForPickupBy(silentRider)) {
            return;
        }
        offers.releaseAccepted(orderId).ifPresent(rider -> slotRelease.release(orderId, rider));
        order.unassignRider();
        queue.add(orderId, order.getReadyAt());
        publisher.publishEvent(new OrderRiderChanged(order));
        log.warn("Order {} taken from silent rider {} and queued again", orderId, silentRider);
    }

    private OfferRow requireOwn(UUID offerId, UUID rider) {
        OfferRow offer = offers.find(offerId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer not found"));
        if (!offer.riderId().equals(rider)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "This offer is not yours");
        }
        return offer;
    }
}
