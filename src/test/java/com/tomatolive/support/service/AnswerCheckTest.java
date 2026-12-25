package com.tomatolive.support.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.support.model.DelayReason;
import com.tomatolive.support.model.OrderInsight;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class AnswerCheckTest {

    private final AnswerCheck check = new AnswerCheck();
    private final TemplateAnswer template = new TemplateAnswer();

    @ParameterizedTest
    @ValueSource(strings = {
            "Your rider has picked up your order and is on the way to you. It should arrive in about 12 minutes.",
            "It has not been delivered yet. It is 7 minutes later than promised because the rider is slow.",
            "Good news: your order will be delivered in 12 minutes!"})
    void acceptsAnswersThatMatchTheFacts(String answer) {
        assertThat(check.isGrounded(answer, order(OrderStatus.PICKED_UP))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Your order has been delivered.", "Your order was cancelled.", "Your food is ready and waiting.",
            "The restaurant is still preparing it.", "It will arrive in 5 minutes.", "Your refund is on its way.",
            "See https://example.com for details.", "\u0905\u0930\u094d\u0921\u0930", "", "   "})
    void rejectsAnswersThatDoNot(String answer) {
        assertThat(check.isGrounded(answer, order(OrderStatus.PICKED_UP))).isFalse();
    }

    @Test
    void rejectsMissingAndVeryLongAnswers() {
        assertThat(check.isGrounded(null, order(OrderStatus.READY))).isFalse();
        assertThat(check.isGrounded("a".repeat(601), order(OrderStatus.READY))).isFalse();
    }

    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    void theTemplatePassesItsOwnCheck(OrderStatus status) {
        for (DelayReason reason : DelayReason.values()) {
            OrderInsight order = new OrderInsight(UUID.randomUUID(), status, true, Instant.now(), 12L, Instant.now(),
                    7, reason, null);
            assertThat(check.isGrounded(template.describe(order), order)).as(template.describe(order)).isTrue();
        }
    }

    private static OrderInsight order(OrderStatus status) {
        return new OrderInsight(UUID.randomUUID(), status, true, Instant.now(), 12L, Instant.now(), 7,
                DelayReason.RIDER_DELAYED, null);
    }
}
