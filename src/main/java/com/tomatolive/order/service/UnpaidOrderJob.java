package com.tomatolive.order.service;

import com.tomatolive.order.model.Order;
import com.tomatolive.order.repository.OrderRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class UnpaidOrderJob {

    private static final Logger log = LoggerFactory.getLogger(UnpaidOrderJob.class);
    private static final int BATCH_SIZE = 500;

    private final OrderRepository orders;
    private final OrderStatusService statuses;
    private final Duration timeout;

    UnpaidOrderJob(OrderRepository orders, OrderStatusService statuses,
            @Value("${app.orders.unpaid-timeout}") Duration timeout) {
        this.orders = orders;
        this.statuses = statuses;
        this.timeout = timeout;
    }

    @Scheduled(fixedDelayString = "${app.orders.unpaid-check-interval}")
    @Transactional
    public void cancelUnpaidOrders() {
        List<Order> unpaid = orders.lockUnpaidBefore(Instant.now().minus(timeout), BATCH_SIZE);
        for (Order order : unpaid) {
            statuses.cancelBySystem(order, "Payment was not received in time");
        }
        if (!unpaid.isEmpty()) {
            log.info("Cancelled {} unpaid orders", unpaid.size());
        }
    }
}
