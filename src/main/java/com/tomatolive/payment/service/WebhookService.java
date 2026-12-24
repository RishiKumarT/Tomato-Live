package com.tomatolive.payment.service;

import com.tomatolive.common.ApiException;
import com.tomatolive.payment.dto.PaymentEvent;
import com.tomatolive.payment.dto.WebhookResponse.Outcome;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    private static final String PAYMENT_SUCCEEDED = "payment.succeeded";
    private static final int MAX_ID_LENGTH = 200;

    private final WebhookSignature signature;
    private final PaymentService payments;
    private final ObjectReader json;

    WebhookService(WebhookSignature signature, PaymentService payments, JsonMapper json) {
        this.signature = signature;
        this.payments = payments;
        this.json = json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    public Outcome receive(String signatureHeader, byte[] body) {
        signature.verify(signatureHeader, body, Instant.now());
        PaymentEvent event = parse(body);
        if (event == null) {
            return Outcome.IGNORED;
        }
        Outcome outcome = payments.paymentSucceeded(event);
        log.info("Payment event {} for order {}: {}", event.id(), event.data().orderId(), outcome);
        return outcome;
    }

    private PaymentEvent parse(byte[] body) {
        PaymentEvent event;
        try {
            JsonNode tree = json.readTree(body);
            JsonNode type = tree.path("type");
            if (!type.isString()) {
                throw ApiException.invalidField("type", "must be a string");
            }
            if (!type.stringValue().equals(PAYMENT_SUCCEEDED)) {
                return null;
            }
            event = json.treeToValue(tree, PaymentEvent.class);
        } catch (JacksonException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST",
                    "Body is not valid JSON, or has a wrong type");
        }
        if (event.id() == null || event.id().isBlank() || event.id().length() > MAX_ID_LENGTH) {
            throw ApiException.invalidField("id", "is required, up to 200 characters");
        }
        if (event.data() == null || event.data().orderId() == null || event.data().amount() == null) {
            throw ApiException.invalidField("data", "order_id and amount are required");
        }
        return event;
    }
}
