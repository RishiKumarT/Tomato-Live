package com.tomatolive.tracking.controller;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.tracking.dto.TrackingUpdate;
import com.tomatolive.tracking.service.TrackingHub;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Tag(name = "Tracking")
@RestController
class TrackingController {

    private final TrackingHub hub;

    TrackingController(TrackingHub hub) {
        this.hub = hub;
    }

    @Operation(summary = "Follow an order live (its customer, or an admin)",
            description = "Server-sent events: snapshot first, then status and location. Every event carries the "
                    + "whole current state. The stream ends when the order is DELIVERED or CANCELLED. Browsers may "
                    + "send the token as ?access_token= because EventSource cannot set headers. Use curl -N to try it.",
            responses = @ApiResponse(responseCode = "200", content = @Content(mediaType = "text/event-stream",
                    schema = @Schema(implementation = TrackingUpdate.class))))
    @Parameter(name = "access_token", description = "The token, instead of the Authorization header",
            in = io.swagger.v3.oas.annotations.enums.ParameterIn.QUERY)
    @GetMapping(path = "/api/orders/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<SseEmitter> track(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Accel-Buffering", "no")
                .body(hub.open(Actor.from(jwt), id));
    }
}
