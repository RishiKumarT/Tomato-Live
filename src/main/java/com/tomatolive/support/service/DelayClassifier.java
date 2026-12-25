package com.tomatolive.support.service;

import com.tomatolive.support.model.DelayReason;
import com.tomatolive.support.repository.OrderTimes;
import com.tomatolive.tracking.config.TrackingProperties;
import com.tomatolive.tracking.dto.TrackingUpdate;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

@Component
class DelayClassifier {

    private static final Duration RIDER_SILENCE = Duration.ofSeconds(60);

    private final TrackingProperties expected;

    DelayClassifier(TrackingProperties expected) {
        this.expected = expected;
    }

    long lateByMinutes(TrackingUpdate order, OrderTimes times) {
        Instant arrival = times.deliveredAt() != null ? times.deliveredAt() : order.eta();
        if (arrival == null || order.promisedAt() == null || !arrival.isAfter(order.promisedAt())) {
            return 0;
        }
        return Math.ceilDiv(Duration.between(order.promisedAt(), arrival).toSeconds(), 60L);
    }

    DelayReason classify(TrackingUpdate order, OrderTimes times, Instant now) {
        boolean late = lateByMinutes(order, times) > 0;
        return switch (order.status()) {
            case PLACED -> DelayReason.PAYMENT_PENDING;
            case ACCEPTED -> late || cookingOverrun(times, now).isPositive()
                    ? DelayReason.RESTAURANT_DELAY : DelayReason.NONE;
            case READY, PICKED_UP -> {
                if (order.riderId() == null) {
                    yield waitingForRider(times, late, now);
                }
                yield isSilent(order, now) ? DelayReason.RIDER_OFFLINE : late ? biggestCause(order, times)
                        : DelayReason.NONE;
            }
            case DELIVERED -> late ? biggestCause(order, times) : DelayReason.NONE;
            case CANCELLED -> DelayReason.NONE;
        };
    }

    private DelayReason waitingForRider(OrderTimes times, boolean late, Instant now) {
        if (times.reassigned()) {
            return DelayReason.RIDER_REASSIGNED;
        }
        boolean longWait = Duration.between(times.readyAt(), now).compareTo(expected.findingRiderTime()) > 0;
        return late || longWait ? DelayReason.NO_RIDER_AVAILABLE : DelayReason.NONE;
    }

    private DelayReason biggestCause(TrackingUpdate order, OrderTimes times) {
        Duration cooking = cookingOverrun(times, times.readyAt());
        Duration finding = times.riderFoundAt() == null ? Duration.ZERO
                : Duration.between(times.readyAt(), times.riderFoundAt());
        Duration riding = Duration.ofMinutes(lateByMinutes(order, times)).plus(expected.promiseMargin())
                .minus(atLeastZero(cooking)).minus(finding);
        if (cooking.compareTo(finding) >= 0 && cooking.compareTo(riding) >= 0) {
            return DelayReason.RESTAURANT_DELAY;
        }
        if (finding.compareTo(riding) >= 0) {
            return times.reassigned() ? DelayReason.RIDER_REASSIGNED : DelayReason.NO_RIDER_AVAILABLE;
        }
        return DelayReason.RIDER_DELAYED;
    }

    private Duration cookingOverrun(OrderTimes times, Instant until) {
        return Duration.between(times.acceptedAt().plus(expected.preparationTime()), until);
    }

    private static boolean isSilent(TrackingUpdate order, Instant now) {
        return order.riderLocation() != null
                && Duration.between(order.riderLocation().updatedAt(), now).compareTo(RIDER_SILENCE) > 0;
    }

    private static Duration atLeastZero(Duration duration) {
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
