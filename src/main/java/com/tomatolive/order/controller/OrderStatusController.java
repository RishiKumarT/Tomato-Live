package com.tomatolive.order.controller;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.order.dto.ChangeStatusRequest;
import com.tomatolive.order.dto.OrderResponse;
import com.tomatolive.order.service.OrderStatusService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Orders")
@RestController
class OrderStatusController {

    private final OrderStatusService statuses;

    OrderStatusController(OrderStatusService statuses) {
        this.statuses = statuses;
    }

    @Operation(summary = "Change an order's status",
            description = "Restaurant: READY. Assigned rider: PICKED_UP, DELIVERED. "
                    + "CANCELLED: customer until READY, restaurant until PICKED_UP, admin until DELIVERED. "
                    + "Payment sets ACCEPTED. An illegal transition is a 409.")
    @PostMapping("/api/orders/{id}/status")
    OrderResponse change(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody ChangeStatusRequest request) {
        return statuses.change(Actor.from(jwt), id, request.status(), request.reason());
    }
}
