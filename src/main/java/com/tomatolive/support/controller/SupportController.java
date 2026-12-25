package com.tomatolive.support.controller;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.support.dto.AskRequest;
import com.tomatolive.support.dto.AskResponse;
import com.tomatolive.support.dto.DelaysResponse;
import com.tomatolive.support.service.InsightService;
import com.tomatolive.support.service.SupportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Support")
@RestController
class SupportController {

    private final SupportService support;
    private final InsightService insights;

    SupportController(SupportService support, InsightService insights) {
        this.support = support;
        this.insights = insights;
    }

    @Operation(summary = "Ask about an order, for example \"where is my order?\" (customer)",
            description = "Without order_id, the latest active order is used. status, eta and delay_reason always "
                    + "come from the database. The X-Answer-Source header names the AI provider, or \"template\".")
    @PostMapping("/api/support/ask")
    ResponseEntity<AskResponse> ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AskRequest request) {
        SupportService.Reply reply = support.ask(Actor.from(jwt), request);
        return ResponseEntity.ok().header("X-Answer-Source", reply.source()).body(reply.response());
    }

    @Operation(summary = "List delayed orders with their reasons (admin)",
            description = "Open orders, and those delivered in the last hour. Reasons are set by rules, not by AI.")
    @GetMapping("/api/ops/delays")
    DelaysResponse delays() {
        return insights.delays();
    }
}
