package com.tomatolive.support.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderTimesRepository {

    private final JdbcClient jdbc;

    OrderTimesRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> currentOrderOf(UUID customer) {
        return jdbc.sql("""
                SELECT id FROM orders WHERE customer_id = ?
                ORDER BY status IN ('DELIVERED', 'CANCELLED'), created_at DESC LIMIT 1""")
                .param(customer).query(UUID.class).optional();
    }

    public List<UUID> openOrRecentlyDelivered(int limit) {
        return jdbc.sql("""
                SELECT id FROM orders
                WHERE status IN ('ACCEPTED', 'READY', 'PICKED_UP')
                   OR status = 'PLACED' AND created_at < now() - interval '2 minutes'
                   OR status = 'DELIVERED' AND delivered_at > now() - interval '1 hour'
                ORDER BY promised_at NULLS LAST, created_at LIMIT ?""")
                .param(limit).query(UUID.class).list();
    }

    public List<OrderTimes> find(Collection<UUID> orderIds) {
        return jdbc.sql("""
                SELECT o.id, o.accepted_at, o.ready_at, o.delivered_at,
                       (SELECT f.created_at FROM offers f WHERE f.order_id = o.id AND f.status = 'ACCEPTED') AS rider_found_at,
                       EXISTS (SELECT 1 FROM offers f WHERE f.order_id = o.id AND f.status = 'RELEASED') AS reassigned
                FROM orders o WHERE o.id = ANY (?)""")
                .param(orderIds.toArray(UUID[]::new))
                .query((row, n) -> new OrderTimes(row.getObject("id", UUID.class), instant(row, "accepted_at"),
                        instant(row, "ready_at"), instant(row, "rider_found_at"), instant(row, "delivered_at"),
                        row.getBoolean("reassigned")))
                .list();
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
