package com.tomatolive.support.service;

import com.tomatolive.order.model.OrderStatus;
import com.tomatolive.support.model.OrderInsight;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
class AnswerCheck {

    private static final int MAX_LENGTH = 600;
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?i)https?:|www\\.|@|refund|compensat|coupon|discount|free of charge|[\\p{L}&&[^\\p{IsLatin}]]");
    private static final Map<OrderStatus, Pattern> CLAIMS = new EnumMap<>(Map.of(
            OrderStatus.ACCEPTED, claim("PREPARING|being (prepared|cooked)"),
            OrderStatus.READY, claim("(food|order|it) is ready"),
            OrderStatus.PICKED_UP, claim("PICKED_UP|picked up|collected your|on (the|its|their) way to you"
                    + "|out for delivery"),
            OrderStatus.DELIVERED, claim("(?<!not )(?<!not yet )(?<!n't )(is|was|been|already|got) delivered|has arrived"),
            OrderStatus.CANCELLED, claim("cancell?ed")));

    boolean isGrounded(String answer, OrderInsight order) {
        if (answer == null || answer.isBlank() || answer.length() > MAX_LENGTH || FORBIDDEN.matcher(answer).find()) {
            return false;
        }
        boolean wrongStatus = CLAIMS.entrySet().stream()
                .anyMatch(claim -> claim.getKey() != order.status() && claim.getValue().matcher(answer).find());
        List<String> known = List.of(String.valueOf(order.etaMinutes()), String.valueOf(order.lateByMinutes()));
        boolean inventedNumber = NUMBER.matcher(answer).results().anyMatch(number -> !known.contains(number.group()));
        return !wrongStatus && !inventedNumber;
    }

    private static Pattern claim(String words) {
        return Pattern.compile("(?i)\\b(" + words + ")\\b");
    }
}
