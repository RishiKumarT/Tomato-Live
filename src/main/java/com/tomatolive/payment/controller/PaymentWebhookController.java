package com.tomatolive.payment.controller;

import com.tomatolive.payment.dto.PaymentEvent;
import com.tomatolive.payment.dto.WebhookResponse;
import com.tomatolive.payment.service.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Payments")
@RestController
class PaymentWebhookController {

    private final WebhookService webhooks;

    PaymentWebhookController(WebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @Operation(summary = "Receive a signed payment event",
            description = "X-Signature is t=<unix seconds>,v1=<hex HMAC-SHA256(secret, \"<t>.<raw body>\")>. "
                    + "A repeated event id is a 200 that changes nothing. Bad signature 401, old timestamp 400, "
                    + "wrong amount 422.",
            requestBody = @RequestBody(required = true,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = PaymentEvent.class))))
    @SecurityRequirements
    @PostMapping("/api/payments/webhook")
    WebhookResponse receive(
            @Parameter(required = true) @RequestHeader(name = "X-Signature", required = false) String signature,
            HttpServletRequest request) throws IOException {
        return new WebhookResponse(webhooks.receive(signature, request.getInputStream().readAllBytes()));
    }
}
