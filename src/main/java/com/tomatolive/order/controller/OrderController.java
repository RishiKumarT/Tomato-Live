package com.tomatolive.order.controller;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.common.ApiException;
import com.tomatolive.order.dto.CreateOrderRequest;
import com.tomatolive.order.dto.OrderResponse;
import com.tomatolive.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Orders")
@RestController
@RequestMapping("/api/orders")
class OrderController {

    private static final int MAX_KEY_LENGTH = 200;

    private final OrderService orders;

    OrderController(OrderService orders) {
        this.orders = orders;
    }

    @Operation(summary = "Place an order (customer)",
            description = "Repeating a request with the same key returns the original order. "
                    + "The same key with a different body is a 422.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<OrderResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(required = true) @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CreateOrderRequest request) {
        if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw ApiException.invalidField("Idempotency-Key", "header is required, up to 200 characters");
        }
        var creation = orders.create(Actor.from(jwt), key, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Idempotent-Replayed", String.valueOf(creation.replayed()))
                .body(creation.order());
    }

    @Operation(summary = "Get an order (its customer, restaurant or rider, or an admin)")
    @GetMapping("/{id}")
    OrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return orders.get(Actor.from(jwt), id);
    }
}
