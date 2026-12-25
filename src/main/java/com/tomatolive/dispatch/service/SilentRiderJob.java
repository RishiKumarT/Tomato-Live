package com.tomatolive.dispatch.service;

import com.tomatolive.dispatch.config.DispatchProperties;
import com.tomatolive.location.service.RiderLocationService;
import com.tomatolive.order.repository.OrderRepository;
import com.tomatolive.order.repository.OrderRepository.Assignment;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SilentRiderJob {

    private final OrderRepository orders;
    private final RiderLocationService locations;
    private final OfferService offers;
    private final DispatchProperties properties;

    SilentRiderJob(OrderRepository orders, RiderLocationService locations, OfferService offers,
            DispatchProperties properties) {
        this.orders = orders;
        this.locations = locations;
        this.offers = offers;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.silent-rider-interval}")
    public void reassignOrdersOfSilentRiders() {
        List<Assignment> waiting = orders.findAssignedBeforePickup();
        if (waiting.isEmpty()) {
            return;
        }
        Set<UUID> riders = waiting.stream().map(Assignment::getRiderId).collect(Collectors.toSet());
        Set<UUID> silent = locations.silentFor(properties.reassignAfter(), riders);
        waiting.stream().filter(assignment -> silent.contains(assignment.getRiderId()))
                .forEach(assignment -> offers.reassign(assignment.getId(), assignment.getRiderId()));
    }
}
