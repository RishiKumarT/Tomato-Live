package com.tomatolive.order.dto;

import com.tomatolive.order.model.OrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ChangeStatusRequest(@NotNull OrderStatus status, @Size(max = 200) String reason) {
}
