package com.tomatolive.support.service;

import com.tomatolive.support.model.OrderInsight;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
class OrderTools {

    static final String ORDER_STATUS = "get_order_status";
    static final String DELAY_REASON = "get_delay_reason";

    static final List<Map<String, Object>> DEFINITIONS = List.of(
            definition(ORDER_STATUS, "Current status of the customer's order and minutes until it arrives"),
            definition(DELAY_REASON, "Whether the customer's order is late, by how much, and the reason"));

    private final TemplateAnswer template;

    OrderTools(TemplateAnswer template) {
        this.template = template;
    }

    Map<String, Object> call(String name, OrderInsight order) {
        Map<String, Object> result = new LinkedHashMap<>();
        switch (name) {
            case ORDER_STATUS -> {
                result.put("status", order.status());
                result.put("meaning", template.status(order));
                result.put("eta_minutes", order.etaMinutes());
            }
            case DELAY_REASON -> {
                result.put("late", order.late());
                result.put("late_by_minutes", order.lateByMinutes());
                result.put("reason", order.delayReason());
                result.put("explanation", template.reason(order));
            }
            default -> result.put("error", "Unknown tool");
        }
        return result;
    }

    private static Map<String, Object> definition(String name, String description) {
        return Map.of("type", "function", "function", Map.of("name", name, "description", description,
                "parameters", Map.of("type", "object", "properties", Map.of())));
    }
}
