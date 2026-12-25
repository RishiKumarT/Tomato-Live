package com.tomatolive.tracking.service;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.auth.model.Role;
import com.tomatolive.common.ApiException;
import com.tomatolive.location.dto.RiderPosition;
import com.tomatolive.location.service.RiderLocationService;
import com.tomatolive.tracking.dto.TrackingUpdate;
import com.tomatolive.tracking.dto.TrackingUpdate.RiderLocation;
import com.tomatolive.tracking.repository.OrderFacts;
import com.tomatolive.tracking.repository.OrderFactsRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TrackingService {

    private static final Logger log = LoggerFactory.getLogger(TrackingService.class);

    private final OrderFactsRepository orders;
    private final RiderLocationService locations;
    private final EtaCalculator eta;

    TrackingService(OrderFactsRepository orders, RiderLocationService locations, EtaCalculator eta) {
        this.orders = orders;
        this.locations = locations;
        this.eta = eta;
    }

    record State(OrderFacts facts, RiderPosition position) {

        State withNewerPositionOf(State other) {
            boolean otherIsNewer = position != null && other.position != null
                    && position.riderId().equals(other.position.riderId())
                    && other.position.seenAt().isAfter(position.seenAt());
            return otherIsNewer ? new State(facts, other.position) : this;
        }
    }

    public void requireMayTrack(Actor actor, UUID orderId) {
        OrderFacts order = orders.find(List.of(orderId)).stream().findFirst().orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        boolean owner = actor.role() == Role.CUSTOMER && order.customerId().equals(actor.id());
        if (!owner && actor.role() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only the customer may track this order");
        }
    }

    public Map<UUID, TrackingUpdate> current(Collection<UUID> orderIds) {
        return load(orderIds).values().stream().map(this::describe)
                .collect(Collectors.toMap(TrackingUpdate::orderId, update -> update));
    }

    Map<UUID, State> load(Collection<UUID> orderIds) {
        List<OrderFacts> found = orders.find(orderIds);
        Set<UUID> riders = found.stream().filter(order -> !order.isFinal()).map(OrderFacts::riderId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, RiderPosition> positions = positions(riders);
        return found.stream().collect(Collectors.toMap(OrderFacts::id,
                order -> new State(order, order.riderId() == null ? null : positions.get(order.riderId()))));
    }

    TrackingUpdate describe(State state) {
        OrderFacts order = state.facts();
        RiderPosition position = state.position();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant arrival = eta.eta(order, position == null ? null : position.point(), now);
        return new TrackingUpdate(order.id(), order.status(), order.riderId(),
                position == null ? null
                        : new RiderLocation(position.point().lat(), position.point().lng(), position.seenAt()),
                arrival,
                arrival == null ? null : Math.ceilDiv(Duration.between(now, arrival).toSeconds(), 60L),
                order.promisedAt(), order.cancelReason(), now);
    }

    private Map<UUID, RiderPosition> positions(Set<UUID> riders) {
        if (riders.isEmpty()) {
            return Map.of();
        }
        try {
            return locations.positions(riders);
        } catch (DataAccessException ex) {
            log.warn("Rider positions are unavailable: {}", ex.getMessage());
            return Map.of();
        }
    }
}
