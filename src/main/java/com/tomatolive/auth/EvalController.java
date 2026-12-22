package com.tomatolive.auth;

import com.tomatolive.common.GeoPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Evaluation")
@RestController
@ConditionalOnBooleanProperty("app.eval.enabled")
class EvalController {

    private static final int DEFAULT_CAPACITY = 2;

    private final AccountService accounts;
    private final TokenService tokens;

    EvalController(AccountService accounts, TokenService tokens) {
        this.accounts = accounts;
        this.tokens = tokens;
    }

    record ActorsRequest(
            @Min(0) @Max(1000) Integer riders,
            @Min(0) @Max(1000) Integer restaurants,
            @Min(0) @Max(1000) Integer customers,
            @NotNull @Valid GeoPoint near,
            @Min(1) @Max(10) Integer riderCapacity) {

        ActorsRequest {
            riders = Objects.requireNonNullElse(riders, 0);
            restaurants = Objects.requireNonNullElse(restaurants, 0);
            customers = Objects.requireNonNullElse(customers, 0);
            riderCapacity = Objects.requireNonNullElse(riderCapacity, DEFAULT_CAPACITY);
        }
    }

    record RiderActor(UUID id, String token, int capacity) {
    }

    record Actor(UUID id, String token) {
    }

    record ActorsResponse(List<RiderActor> riders, List<Actor> restaurants, List<Actor> customers) {
    }

    @Operation(summary = "Create test actors and their tokens")
    @SecurityRequirements
    @PostMapping("/api/eval/actors")
    ActorsResponse create(@Valid @RequestBody ActorsRequest request) {
        int capacity = request.riderCapacity();
        var actors = accounts.createEvalActors(
                request.riders(), request.restaurants(), request.customers(), request.near(), capacity);
        return new ActorsResponse(
                actors.riders().stream().map(u -> new RiderActor(u.getId(), tokens.issue(u), capacity)).toList(),
                actors.restaurants().stream().map(this::actor).toList(),
                actors.customers().stream().map(this::actor).toList());
    }

    private Actor actor(User user) {
        return new Actor(user.getId(), tokens.issue(user));
    }
}
