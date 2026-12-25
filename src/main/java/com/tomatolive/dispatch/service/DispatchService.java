package com.tomatolive.dispatch.service;

import com.tomatolive.dispatch.config.DispatchProperties;
import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import com.tomatolive.dispatch.repository.DispatchQueueRepository.Search;
import com.tomatolive.dispatch.repository.OfferRepository;
import com.tomatolive.dispatch.repository.RiderSlotRepository;
import com.tomatolive.location.dto.NearbyRider;
import com.tomatolive.location.service.RiderLocationService;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.repository.OrderRepository;
import com.tomatolive.order.service.OrderStatusService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);
    private static final int MAX_CANDIDATES = 1000;

    private final OrderRepository orders;
    private final OrderStatusService statuses;
    private final DispatchQueueRepository queue;
    private final OfferRepository offers;
    private final RiderSlotRepository slots;
    private final SlotRelease slotRelease;
    private final RiderLocationService locations;
    private final TransactionTemplate transaction;
    private final DispatchProperties properties;

    DispatchService(OrderRepository orders, OrderStatusService statuses, DispatchQueueRepository queue,
            OfferRepository offers, RiderSlotRepository slots, SlotRelease slotRelease, RiderLocationService locations,
            TransactionTemplate transaction, DispatchProperties properties) {
        this.orders = orders;
        this.statuses = statuses;
        this.queue = queue;
        this.offers = offers;
        this.slots = slots;
        this.slotRelease = slotRelease;
        this.locations = locations;
        this.transaction = transaction;
        this.properties = properties;
    }

    private enum Attempt {
        OFFERED, RIDER_FULL, NOT_NEEDED
    }

    public void dispatch(UUID orderId) {
        Optional<Search> search = transaction.execute(tx -> startSearch(orderId));
        if (search.isEmpty()) {
            return;
        }
        int round = search.get().round();
        List<UUID> free = freeRidersNearestFirst(search.get());
        Set<UUID> tried = offers.ridersTried(orderId, round);
        List<UUID> candidates = free.stream().filter(rider -> !tried.contains(rider)).toList();
        if (candidates.isEmpty()) {
            candidates = free;
            round++;
        }
        for (UUID rider : candidates) {
            int offerRound = round;
            if (transaction.execute(tx -> offer(orderId, rider, offerRound)) != Attempt.RIDER_FULL) {
                return;
            }
        }
        queue.retryLater(orderId);
    }

    private Optional<Search> startSearch(UUID orderId) {
        Order order = orders.findForUpdate(orderId).orElseThrow();
        if (!order.awaitsRider()) {
            queue.remove(orderId);
            return Optional.empty();
        }
        offers.expireOverdue(orderId).ifPresent(rider -> {
            slotRelease.release(orderId, rider);
            log.info("Offer for order {} to rider {} expired", orderId, rider);
        });
        if (offers.hasPending(orderId)) {
            queue.wakeWhenOfferExpires(orderId);
            return Optional.empty();
        }
        if (queue.hasWaitedFor(orderId, properties.giveUpAfter())) {
            statuses.cancelBySystem(order, "No rider was available");
            log.warn("Order {} cancelled, no rider took it", orderId);
            return Optional.empty();
        }
        return Optional.of(queue.search(orderId));
    }

    private List<UUID> freeRidersNearestFirst(Search search) {
        List<UUID> online = locations.nearestOnline(search.restaurant(), properties.radiusKm(), MAX_CANDIDATES)
                .stream().map(NearbyRider::id).toList();
        Set<UUID> free = slots.withFreeSlot(online);
        return online.stream().filter(free::contains).toList();
    }

    private Attempt offer(UUID orderId, UUID rider, int round) {
        Order order = orders.findForUpdate(orderId).orElseThrow();
        if (!order.awaitsRider() || offers.hasPending(orderId)) {
            return Attempt.NOT_NEEDED;
        }
        if (!slots.reserve(rider)) {
            return Attempt.RIDER_FULL;
        }
        offers.insert(orderId, rider, round, properties.offerTtl());
        queue.wakeWhenOfferExpires(orderId);
        log.info("Order {} offered to rider {}", orderId, rider);
        return Attempt.OFFERED;
    }
}
