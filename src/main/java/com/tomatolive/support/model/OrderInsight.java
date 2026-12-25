package com.tomatolive.support.model;

import com.tomatolive.order.model.OrderStatus;
import java.time.Instant;
import java.util.UUID;

public record OrderInsight(
        UUID orderId,
        OrderStatus status,
        boolean riderAssigned,
        Instant eta,
        Long etaMinutes,
        Instant promisedAt,
        long lateByMinutes,
        DelayReason delayReason,
        String cancelReason) {

    public boolean late() {
        return lateByMinutes > 0;
    }
}
