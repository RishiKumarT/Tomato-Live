package com.tomatolive.payment.dto;

public record WebhookResponse(Outcome outcome) {

    public enum Outcome {
        ACCEPTED, REFUND_DUE, DUPLICATE, IGNORED
    }
}
