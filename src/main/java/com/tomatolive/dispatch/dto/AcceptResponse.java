package com.tomatolive.dispatch.dto;

import java.util.UUID;

public record AcceptResponse(UUID offerId, UUID orderId, String status) {
}
