package com.tomatolive.order.service;

import static com.tomatolive.order.model.OrderStatus.ACCEPTED;
import static com.tomatolive.order.model.OrderStatus.CANCELLED;
import static com.tomatolive.order.model.OrderStatus.DELIVERED;
import static com.tomatolive.order.model.OrderStatus.PICKED_UP;
import static com.tomatolive.order.model.OrderStatus.PLACED;
import static com.tomatolive.order.model.OrderStatus.READY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.tomatolive.auth.model.Role;
import com.tomatolive.common.ApiException;
import com.tomatolive.order.model.OrderStatus;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OrderRulesTest {

    record Change(OrderStatus from, OrderStatus to, Role role) {
    }

    @Test
    void onlyTheListedChangesAreAllowed() {
        Set<Change> allowed = new HashSet<>();
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                for (Role role : Role.values()) {
                    try {
                        OrderRules.check(from, to, role);
                        allowed.add(new Change(from, to, role));
                    } catch (ApiException rejected) {
                        assertThat(rejected.status().value()).isIn(403, 409);
                    }
                }
            }
        }
        assertThat(allowed).containsExactlyInAnyOrder(
                new Change(ACCEPTED, READY, Role.RESTAURANT),
                new Change(READY, PICKED_UP, Role.RIDER),
                new Change(PICKED_UP, DELIVERED, Role.RIDER),
                new Change(PLACED, CANCELLED, Role.CUSTOMER),
                new Change(PLACED, CANCELLED, Role.RESTAURANT),
                new Change(PLACED, CANCELLED, Role.ADMIN),
                new Change(ACCEPTED, CANCELLED, Role.CUSTOMER),
                new Change(ACCEPTED, CANCELLED, Role.RESTAURANT),
                new Change(ACCEPTED, CANCELLED, Role.ADMIN),
                new Change(READY, CANCELLED, Role.RESTAURANT),
                new Change(READY, CANCELLED, Role.ADMIN),
                new Change(PICKED_UP, CANCELLED, Role.ADMIN));
    }

    @ParameterizedTest
    @CsvSource({
            "PLACED, READY, RESTAURANT, ILLEGAL_TRANSITION",
            "PLACED, ACCEPTED, RESTAURANT, PAYMENT_REQUIRED",
            "PLACED, ACCEPTED, CUSTOMER, FORBIDDEN",
            "ACCEPTED, READY, CUSTOMER, FORBIDDEN",
            "READY, CANCELLED, CUSTOMER, ILLEGAL_TRANSITION",
            "READY, CANCELLED, RIDER, FORBIDDEN",
            "CANCELLED, READY, RESTAURANT, ILLEGAL_TRANSITION",
            "DELIVERED, CANCELLED, ADMIN, ILLEGAL_TRANSITION"})
    void explainsWhyAChangeIsRejected(OrderStatus from, OrderStatus to, Role role, String code) {
        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> OrderRules.check(from, to, role))
                .satisfies(ex -> assertThat(ex.code()).isEqualTo(code));
    }
}
