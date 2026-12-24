package com.tomatolive.auth.controller;

import com.tomatolive.auth.dto.ActorsRequest;
import com.tomatolive.auth.dto.ActorsResponse;
import com.tomatolive.auth.model.User;
import com.tomatolive.auth.service.AccountService;
import com.tomatolive.auth.service.TokenService;
import com.tomatolive.location.service.RiderLocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Evaluation")
@RestController
@ConditionalOnBooleanProperty("app.eval.enabled")
class EvalController {

    private final AccountService accounts;
    private final TokenService tokens;
    private final RiderLocationService locations;

    EvalController(AccountService accounts, TokenService tokens, RiderLocationService locations) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.locations = locations;
    }

    @Operation(summary = "Create test actors and their tokens")
    @SecurityRequirements
    @PostMapping("/api/eval/actors")
    ActorsResponse create(@Valid @RequestBody ActorsRequest request) {
        int capacity = request.riderCapacity();
        var actors = accounts.createEvalActors(
                request.riders(), request.restaurants(), request.customers(), request.near(), capacity);
        locations.placeNear(actors.riders().stream().map(User::getId).toList(), request.near());
        return new ActorsResponse(
                actors.riders().stream()
                        .map(u -> new ActorsResponse.RiderActor(u.getId(), tokens.issue(u), capacity))
                        .toList(),
                actors.restaurants().stream().map(this::actor).toList(),
                actors.customers().stream().map(this::actor).toList());
    }

    private ActorsResponse.Actor actor(User user) {
        return new ActorsResponse.Actor(user.getId(), tokens.issue(user));
    }
}
