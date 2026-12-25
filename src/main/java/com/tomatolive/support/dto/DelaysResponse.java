package com.tomatolive.support.dto;

import com.tomatolive.support.model.DelayReason;
import com.tomatolive.support.model.OrderInsight;
import java.util.List;
import java.util.Map;

public record DelaysResponse(Map<DelayReason, Long> counts, List<OrderInsight> orders) {
}
