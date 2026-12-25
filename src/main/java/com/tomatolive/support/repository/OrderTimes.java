package com.tomatolive.support.repository;

import java.time.Instant;
import java.util.UUID;

public record OrderTimes(
        UUID id,
        Instant acceptedAt,
        Instant readyAt,
        Instant riderFoundAt,
        Instant deliveredAt,
        boolean reassigned) {
}
