package com.tomatolive.payment.service;

import com.tomatolive.common.ApiException;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.repository.OrderRepository;
import com.tomatolive.order.service.OrderStatusService;
import com.tomatolive.payment.dto.PaymentEvent;
import com.tomatolive.payment.dto.WebhookResponse.Outcome;
import com.tomatolive.payment.repository.PaymentEventRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {

    private final OrderRepository orders;
    private final OrderStatusService statuses;
    private final PaymentEventRepository events;

    PaymentService(OrderRepository orders, OrderStatusService statuses, PaymentEventRepository events) {
        this.orders = orders;
        this.statuses = statuses;
        this.events = events;
    }

    @Transactional
    public Outcome paymentSucceeded(PaymentEvent event) {
        Order order = orders.findForUpdate(event.data().orderId()).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        if (order.getTotal().compareTo(event.data().amount()) != 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "AMOUNT_MISMATCH",
                    "The amount does not match the order total");
        }
        Outcome outcome = order.awaitsPayment() ? Outcome.ACCEPTED : Outcome.REFUND_DUE;
        if (!events.insertIfNew(event, outcome)) {
            return Outcome.DUPLICATE;
        }
        statuses.applyPayment(order);
        return outcome;
    }
}
