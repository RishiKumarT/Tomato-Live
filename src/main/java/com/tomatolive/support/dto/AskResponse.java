package com.tomatolive.support.dto;

import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.support.model.DelayReason;
import java.time.Instant;
import java.util.UUID;

public record AskResponse(String answer, UUID orderId, OrderStatus status, Instant eta, DelayReason delayReason) {
}
