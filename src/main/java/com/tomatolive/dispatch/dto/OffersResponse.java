package com.tomatolive.dispatch.dto;

import java.util.List;
import java.util.UUID;

public record OffersResponse(List<Offer> offers) {

    public record Offer(UUID offerId, UUID orderId) {
    }
}
