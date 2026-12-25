package com.tomatolive.support.service;

import com.tomatolive.support.dto.DelaysResponse;
import com.tomatolive.support.model.DelayReason;
import com.tomatolive.support.model.OrderInsight;
import com.tomatolive.support.repository.OrderTimes;
import com.tomatolive.support.repository.OrderTimesRepository;
import com.tomatolive.tracking.dto.TrackingUpdate;
import com.tomatolive.tracking.service.TrackingService;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class InsightService {

    private static final int MAX_ORDERS = 500;

    private final OrderTimesRepository orders;
    private final TrackingService tracking;
    private final DelayClassifier delays;

    InsightService(OrderTimesRepository orders, TrackingService tracking, DelayClassifier delays) {
        this.orders = orders;
        this.tracking = tracking;
        this.delays = delays;
    }

    OrderInsight of(UUID orderId) {
        return of(List.of(orderId)).getFirst();
    }

    public DelaysResponse delays() {
        List<OrderInsight> delayed = of(orders.openOrRecentlyDelivered(MAX_ORDERS)).stream()
                .filter(order -> order.delayReason() != DelayReason.NONE).toList();
        Map<DelayReason, Long> counts = delayed.stream()
                .collect(Collectors.groupingBy(OrderInsight::delayReason, TreeMap::new, Collectors.counting()));
        return new DelaysResponse(counts, delayed);
    }

    private List<OrderInsight> of(Collection<UUID> orderIds) {
        Map<UUID, OrderTimes> times = orders.find(orderIds).stream()
                .collect(Collectors.toMap(OrderTimes::id, Function.identity()));
        Map<UUID, TrackingUpdate> updates = tracking.current(orderIds);
        Instant now = Instant.now();
        return orderIds.stream().filter(updates::containsKey)
                .map(id -> describe(updates.get(id), times.get(id), now)).toList();
    }

    private OrderInsight describe(TrackingUpdate order, OrderTimes times, Instant now) {
        return new OrderInsight(order.orderId(), order.status(), order.riderId() != null, order.eta(),
                order.etaMinutes(), order.promisedAt(), delays.lateByMinutes(order, times),
                delays.classify(order, times, now), order.cancelReason());
    }
}
