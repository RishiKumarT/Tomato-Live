package com.tomatolive.payment.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentEvent(String id, String type, Data data) {

    public record Data(UUID orderId, BigDecimal amount) {
    }
}
