package com.tomatolive.support.service;

import com.tomatolive.support.model.OrderInsight;
import org.springframework.stereotype.Component;

@Component
class TemplateAnswer {

    String describe(OrderInsight order) {
        return (status(order) + arrival(order) + delay(order)).strip();
    }

    String status(OrderInsight order) {
        return switch (order.status()) {
            case PLACED -> "Your order is placed and waiting for payment.";
            case ACCEPTED -> "Your order is accepted and the restaurant is preparing it.";
            case READY -> order.riderAssigned()
                    ? "Your food is ready and a rider is on the way to collect it."
                    : "Your food is ready and we are finding a rider.";
            case PICKED_UP -> "Your rider has picked up your order and is on the way to you.";
            case DELIVERED -> "Your order has been delivered.";
            case CANCELLED -> "Your order was cancelled."
                    + (order.cancelReason() == null ? "" : " Reason: " + order.cancelReason() + ".");
        };
    }

    String reason(OrderInsight order) {
        return switch (order.delayReason()) {
            case PAYMENT_PENDING -> "The restaurant starts after the payment succeeds.";
            case RESTAURANT_DELAY -> "The restaurant is taking longer than planned to prepare it.";
            case NO_RIDER_AVAILABLE -> "It took longer than usual to find a free rider.";
            case RIDER_REASSIGNED -> "The first rider could not continue, so the order needed another rider.";
            case RIDER_DELAYED -> "The rider is taking longer than planned.";
            case RIDER_OFFLINE -> "We have lost contact with the rider for the moment.";
            case NONE -> order.late() ? "" : "It is not running late.";
        };
    }

    private String arrival(OrderInsight order) {
        return order.etaMinutes() == null ? "" : " It should arrive in about " + minutes(order.etaMinutes()) + ".";
    }

    private String delay(OrderInsight order) {
        String late = order.late() ? " That is " + minutes(order.lateByMinutes()) + " later than promised." : "";
        String reason = switch (order.status()) {
            case DELIVERED -> order.late() ? " " + reason(order) : "";
            case CANCELLED -> "";
            default -> " " + reason(order);
        };
        return late + reason;
    }

    private static String minutes(long count) {
        return count + (count == 1 ? " minute" : " minutes");
    }
}
