package com.tomatolive.dispatch.controller;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.dispatch.dto.AcceptResponse;
import com.tomatolive.dispatch.dto.OffersResponse;
import com.tomatolive.dispatch.service.OfferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Offers")
@RestController
@RequestMapping("/api/riders/{id}/offers")
class OfferController {

    private final OfferService offers;

    OfferController(OfferService offers) {
        this.offers = offers;
    }

    @Operation(summary = "List the rider's open offers (that rider)")
    @GetMapping
    OffersResponse open(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Actor.from(jwt).requireId(id);
        return offers.openFor(id);
    }

    @Operation(summary = "Accept an offer within 30 seconds (that rider)",
            description = "Accepting twice is a 200. An expired or withdrawn offer is a 409.")
    @PostMapping("/{offerId}/accept")
    AcceptResponse accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID offerId) {
        Actor.from(jwt).requireId(id);
        return offers.accept(id, offerId);
    }
}
