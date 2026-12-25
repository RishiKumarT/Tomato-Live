package com.tomatolive.tracking.service;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.tracking.config.TrackingProperties;
import com.tomatolive.tracking.repository.OrderFacts;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class EtaCalculator {

    private final TrackingProperties properties;

    EtaCalculator(TrackingProperties properties) {
        this.properties = properties;
    }

    public Instant eta(OrderFacts order, GeoPoint rider, Instant now) {
        Duration lastLeg = travel(List.of(order.restaurant(), order.destination()));
        return switch (order.status()) {
            case PLACED, DELIVERED, CANCELLED -> null;
            case ACCEPTED -> latest(now, order.acceptedAt().plus(properties.preparationTime())).plus(lastLeg);
            case READY -> order.riderId() == null || rider == null
                    ? now.plus(properties.findingRiderTime()).plus(lastLeg)
                    : now.plus(travel(route(rider, order.earlierStops(), order.restaurant(), order.destination())));
            case PICKED_UP -> rider == null
                    ? now.plus(lastLeg)
                    : now.plus(travel(route(rider, order.earlierStops(), order.destination())));
        };
    }

    public Instant promise(GeoPoint restaurant, GeoPoint destination, Instant acceptedAt) {
        return acceptedAt.plus(properties.preparationTime()).plus(travel(List.of(restaurant, destination)))
                .plus(properties.promiseMargin());
    }

    private Duration travel(List<GeoPoint> route) {
        double km = 0;
        for (int i = 1; i < route.size(); i++) {
            km += route.get(i - 1).distanceKm(route.get(i));
        }
        return Duration.ofSeconds(Math.round(km * properties.detourFactor() / properties.speedKmh() * 3600));
    }

    private static List<GeoPoint> route(GeoPoint rider, List<GeoPoint> earlierStops, GeoPoint... rest) {
        List<GeoPoint> route = new ArrayList<>();
        route.add(rider);
        route.addAll(earlierStops);
        route.addAll(List.of(rest));
        return route;
    }

    private static Instant latest(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
