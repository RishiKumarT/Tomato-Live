package com.tomatolive.payment.repository;

import com.tomatolive.payment.dto.PaymentEvent;
import com.tomatolive.payment.dto.WebhookResponse.Outcome;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentEventRepository {

    private final JdbcClient jdbc;

    PaymentEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insertIfNew(PaymentEvent event, Outcome outcome) {
        return jdbc.sql("""
                INSERT INTO payment_events (id, order_id, amount, outcome, received_at)
                VALUES (?, ?, ?, ?, now())
                ON CONFLICT (id) DO NOTHING""")
                .params(event.id(), event.data().orderId(), event.data().amount(), outcome.name())
                .update() == 1;
    }
}
