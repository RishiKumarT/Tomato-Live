package com.tomatolive.order.service;

import static com.tomatolive.order.model.OrderStatus.ACCEPTED;
import static com.tomatolive.order.model.OrderStatus.CANCELLED;
import static com.tomatolive.order.model.OrderStatus.DELIVERED;
import static com.tomatolive.order.model.OrderStatus.PICKED_UP;
import static com.tomatolive.order.model.OrderStatus.PLACED;
import static com.tomatolive.order.model.OrderStatus.READY;

import com.tomatolive.auth.model.Role;
import com.tomatolive.common.ApiException;
import com.tomatolive.order.model.OrderStatus;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;

final class OrderRules {

    private static final Map<OrderStatus, Map<Role, Set<OrderStatus>>> ALLOWED_FROM = Map.of(
            PLACED, Map.of(),
            ACCEPTED, Map.of(Role.RESTAURANT, Set.of()),
            READY, Map.of(Role.RESTAURANT, Set.of(ACCEPTED)),
            PICKED_UP, Map.of(Role.RIDER, Set.of(READY)),
            DELIVERED, Map.of(Role.RIDER, Set.of(PICKED_UP)),
            CANCELLED, Map.of(
                    Role.CUSTOMER, Set.of(PLACED, ACCEPTED),
                    Role.RESTAURANT, Set.of(PLACED, ACCEPTED, READY),
                    Role.ADMIN, Set.of(PLACED, ACCEPTED, READY, PICKED_UP)));

    private OrderRules() {
    }

    static void check(OrderStatus from, OrderStatus to, Role role) {
        Map<Role, Set<OrderStatus>> allowedByRole = ALLOWED_FROM.get(to);
        if (!allowedByRole.isEmpty() && !allowedByRole.containsKey(role)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Your role may not set status " + to);
        }
        if (from == PLACED && to == ACCEPTED) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_REQUIRED",
                    "The order is accepted when its payment succeeds");
        }
        if (!allowedByRole.getOrDefault(role, Set.of()).contains(from)) {
            throw new ApiException(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION",
                    "Cannot change status from " + from + " to " + to);
        }
    }
}
