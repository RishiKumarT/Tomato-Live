package com.tomatolive.dispatch.repository;

import com.tomatolive.common.GeoPoint;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DispatchQueueRepository {

    private final JdbcClient jdbc;

    DispatchQueueRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Search(GeoPoint restaurant, int round) {
    }

    public void add(UUID orderId, Instant readyAt) {
        jdbc.sql("""
                INSERT INTO dispatch_queue (order_id, ready_at, round)
                VALUES (?, ?, (SELECT coalesce(max(round), 1) FROM offers WHERE order_id = ?))""")
                .params(orderId, OffsetDateTime.ofInstant(readyAt, ZoneOffset.UTC), orderId).update();
    }

    public void remove(UUID orderId) {
        jdbc.sql("DELETE FROM dispatch_queue WHERE order_id = ?").param(orderId).update();
    }

    public List<UUID> claimDue(int limit, Duration lease) {
        return jdbc.sql("""
                WITH due AS (
                    SELECT order_id FROM dispatch_queue
                    WHERE run_at <= clock_timestamp()
                    ORDER BY ready_at LIMIT ?
                    FOR UPDATE SKIP LOCKED),
                claimed AS (
                    UPDATE dispatch_queue q
                    SET run_at = clock_timestamp() + make_interval(secs => ?)
                    FROM due WHERE q.order_id = due.order_id
                    RETURNING q.order_id, q.ready_at)
                SELECT order_id FROM claimed ORDER BY ready_at""")
                .params(limit, OfferRepository.seconds(lease)).query(UUID.class).list();
    }

    public boolean hasWaitedFor(UUID orderId, Duration limit) {
        return jdbc.sql("""
                SELECT queued_at <= clock_timestamp() - make_interval(secs => ?)
                FROM dispatch_queue WHERE order_id = ?""")
                .params(OfferRepository.seconds(limit), orderId).query(Boolean.class).optional().orElse(false);
    }

    public Search search(UUID orderId) {
        return jdbc.sql("""
                SELECT r.lat, r.lng, q.round
                FROM dispatch_queue q
                JOIN orders o ON o.id = q.order_id
                JOIN restaurants r ON r.user_id = o.restaurant_id
                WHERE q.order_id = ?""")
                .param(orderId)
                .query((row, n) -> new Search(new GeoPoint(row.getDouble("lat"), row.getDouble("lng")),
                        row.getInt("round")))
                .single();
    }

    public void wakeWhenOfferExpires(UUID orderId) {
        jdbc.sql("""
                UPDATE dispatch_queue q SET run_at = o.expires_at, round = o.round
                FROM offers o
                WHERE q.order_id = ? AND o.order_id = q.order_id AND o.status = 'PENDING'""")
                .param(orderId).update();
    }

    public void retryLater(UUID orderId) {
        jdbc.sql("""
                UPDATE dispatch_queue
                SET run_at = clock_timestamp()
                    + least(greatest((clock_timestamp() - ready_at) / 10, interval '2 seconds'), interval '15 seconds')
                WHERE order_id = ?""")
                .param(orderId).update();
    }

    public void wakeOldestWaiting(int limit) {
        jdbc.sql("""
                UPDATE dispatch_queue SET run_at = clock_timestamp()
                WHERE order_id IN (
                    SELECT q.order_id FROM dispatch_queue q
                    WHERE q.run_at > clock_timestamp()
                      AND NOT EXISTS (SELECT 1 FROM offers o WHERE o.order_id = q.order_id AND o.status = 'PENDING')
                    ORDER BY q.ready_at LIMIT ?
                    FOR UPDATE SKIP LOCKED)""")
                .param(limit).update();
    }
}
