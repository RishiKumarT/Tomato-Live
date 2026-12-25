package com.tomatolive.support.service;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.support.dto.AskRequest;
import com.tomatolive.support.dto.AskResponse;
import com.tomatolive.support.model.OrderInsight;
import com.tomatolive.support.repository.OrderTimesRepository;
import com.tomatolive.support.service.Assistant.Answer;
import com.tomatolive.tracking.service.TrackingService;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class SupportService {

    private static final Pattern ORDER_ID =
            Pattern.compile("(?i)\\b[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b");

    private final OrderTimesRepository orders;
    private final TrackingService tracking;
    private final InsightService insights;
    private final Assistant assistant;
    private final TemplateAnswer template;

    SupportService(OrderTimesRepository orders, TrackingService tracking, InsightService insights,
            Assistant assistant, TemplateAnswer template) {
        this.orders = orders;
        this.tracking = tracking;
        this.insights = insights;
        this.assistant = assistant;
        this.template = template;
    }

    public record Reply(AskResponse response, String source) {
    }

    public Reply ask(Actor customer, AskRequest request) {
        Optional<UUID> orderId = Optional.ofNullable(request.orderId())
                .or(() -> ORDER_ID.matcher(request.question()).results().map(MatchResult::group)
                        .map(UUID::fromString).findFirst())
                .or(() -> orders.currentOrderOf(customer.id()));
        if (orderId.isEmpty()) {
            return new Reply(new AskResponse("You have no orders yet.", null, null, null, null), "template");
        }
        tracking.requireMayTrack(customer, orderId.get());
        OrderInsight order = insights.of(orderId.get());
        Answer answer = assistant.answer(request.question(), order)
                .orElseGet(() -> new Answer(template.describe(order), "template"));
        return new Reply(new AskResponse(answer.text(), order.orderId(), order.status(), order.eta(),
                order.delayReason()), answer.provider());
    }
}
