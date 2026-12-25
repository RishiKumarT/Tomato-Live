package com.tomatolive.tracking.service;

import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderRiderChanged;
import com.tomatolive.order.model.OrderStatusChanged;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderChangePublisher {

    public static final String CHANNEL = "orders:changes";

    private static final Logger log = LoggerFactory.getLogger(OrderChangePublisher.class);

    private final StringRedisTemplate redis;

    OrderChangePublisher(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @TransactionalEventListener
    void on(OrderStatusChanged event) {
        publish(event.order());
    }

    @TransactionalEventListener
    void on(OrderRiderChanged event) {
        publish(event.order());
    }

    private void publish(Order order) {
        String message = order.getId() + " " + order.getRiderId();
        Thread.startVirtualThread(() -> {
            try {
                redis.convertAndSend(CHANNEL, message);
            } catch (DataAccessException ex) {
                log.warn("Change not published, streams catch up at the next refresh: {}", ex.getMessage());
            }
        });
    }
}
