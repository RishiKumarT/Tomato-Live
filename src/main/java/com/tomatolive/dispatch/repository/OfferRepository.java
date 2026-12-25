package com.tomatolive.dispatch.repository;

import com.tomatolive.dispatch.dto.OffersResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OfferRepository {

    private final JdbcClient jdbc;

    OfferRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public enum OfferStatus {
        PENDING, ACCEPTED, EXPIRED, WITHDRAWN, RELEASED
    }

    public record OfferRow(UUID orderId, UUID riderId, OfferStatus status, boolean overdue) {
    }

    public Optional<OfferRow> find(UUID offerId) {
        return jdbc.sql("""
                SELECT order_id, rider_id, status, expires_at <= clock_timestamp() AS overdue
                FROM offers WHERE id = ?""")
                .param(offerId).query(OfferRow.class).optional();
    }

    public List<OffersResponse.Offer> openFor(UUID riderId) {
        return jdbc.sql("""
                SELECT id AS offer_id, order_id FROM offers
                WHERE rider_id = ? AND status = 'PENDING' AND expires_at > clock_timestamp()
                ORDER BY created_at""")
                .param(riderId).query(OffersResponse.Offer.class).list();
    }

    public void insert(UUID orderId, UUID riderId, int round, Duration ttl) {
        jdbc.sql("""
                INSERT INTO offers (order_id, rider_id, round, expires_at)
                VALUES (?, ?, ?, clock_timestamp() + make_interval(secs => ?))""")
                .params(orderId, riderId, round, seconds(ttl)).update();
    }

    public void accept(UUID offerId) {
        jdbc.sql("UPDATE offers SET status = 'ACCEPTED' WHERE id = ?").param(offerId).update();
    }

    public Optional<UUID> expireOverdue(UUID orderId) {
        return jdbc.sql("""
                UPDATE offers SET status = 'EXPIRED'
                WHERE order_id = ? AND status = 'PENDING' AND expires_at <= clock_timestamp()
                RETURNING rider_id""")
                .param(orderId).query(UUID.class).optional();
    }

    public Optional<UUID> withdrawPending(UUID orderId) {
        return jdbc.sql("""
                UPDATE offers SET status = 'WITHDRAWN' WHERE order_id = ? AND status = 'PENDING'
                RETURNING rider_id""")
                .param(orderId).query(UUID.class).optional();
    }

    public Optional<UUID> releaseAccepted(UUID orderId) {
        return jdbc.sql("""
                UPDATE offers SET status = 'RELEASED' WHERE order_id = ? AND status = 'ACCEPTED'
                RETURNING rider_id""")
                .param(orderId).query(UUID.class).optional();
    }

    public boolean hasPending(UUID orderId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM offers WHERE order_id = ? AND status = 'PENDING')")
                .param(orderId).query(Boolean.class).single();
    }

    public Set<UUID> ridersTried(UUID orderId, int round) {
        return jdbc.sql("SELECT rider_id FROM offers WHERE order_id = ? AND round = ?")
                .params(orderId, round).query(UUID.class).set();
    }

    static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }
}
