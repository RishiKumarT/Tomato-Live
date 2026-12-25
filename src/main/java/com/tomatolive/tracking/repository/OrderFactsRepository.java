package com.tomatolive.tracking.repository;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.order.model.OrderStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderFactsRepository {

    private static final String FACTS = """
            SELECT o.id, o.customer_id, o.status, o.rider_id, r.lat AS restaurant_lat, r.lng AS restaurant_lng,
                   o.delivery_lat, o.delivery_lng, o.accepted_at, o.promised_at, o.cancel_reason
            FROM orders o JOIN restaurants r ON r.user_id = o.restaurant_id
            """;

    private final JdbcClient jdbc;

    OrderFactsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<OrderFacts> find(Collection<UUID> orderIds) {
        List<OrderFacts> found = jdbc.sql(FACTS + "WHERE o.id = ANY (?)")
                .param(orderIds.toArray(UUID[]::new)).query(OrderFactsRepository::map).list();
        UUID[] riders = found.stream().filter(order -> order.riderId() != null && !order.isFinal())
                .map(OrderFacts::riderId).distinct().toArray(UUID[]::new);
        if (riders.length == 0) {
            return found;
        }
        Map<UUID, List<OrderFacts>> routes = jdbc.sql(FACTS + """
                WHERE o.rider_id = ANY (?) AND o.status IN ('READY', 'PICKED_UP')
                ORDER BY o.picked_up_at NULLS LAST, o.ready_at, o.id""")
                .param(riders).query(OrderFactsRepository::map).list().stream()
                .collect(Collectors.groupingBy(OrderFacts::riderId));
        return found.stream()
                .map(order -> order.after(stopsBefore(order, routes.getOrDefault(order.riderId(), List.of()))))
                .toList();
    }

    private static List<GeoPoint> stopsBefore(OrderFacts order, List<OrderFacts> route) {
        List<GeoPoint> stops = new ArrayList<>();
        for (OrderFacts earlier : route) {
            if (earlier.id().equals(order.id())) {
                return stops;
            }
            if (earlier.status() == OrderStatus.READY) {
                stops.add(earlier.restaurant());
            }
            stops.add(earlier.destination());
        }
        return List.of();
    }

    private static OrderFacts map(ResultSet row, int number) throws SQLException {
        return new OrderFacts(
                row.getObject("id", UUID.class),
                row.getObject("customer_id", UUID.class),
                OrderStatus.valueOf(row.getString("status")),
                row.getObject("rider_id", UUID.class),
                new GeoPoint(row.getDouble("restaurant_lat"), row.getDouble("restaurant_lng")),
                new GeoPoint(row.getDouble("delivery_lat"), row.getDouble("delivery_lng")),
                instant(row, "accepted_at"),
                instant(row, "promised_at"),
                row.getString("cancel_reason"),
                List.of());
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
