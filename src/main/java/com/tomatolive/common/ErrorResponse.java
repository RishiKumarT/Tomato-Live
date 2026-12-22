package com.tomatolive.common;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.slf4j.MDC;

public record ErrorResponse(Body error) {

    @Schema(name = "Error")
    public record Body(String code, String message, List<FieldIssue> details, String requestId) {
    }

    public record FieldIssue(String field, String message) {
    }

    public static ErrorResponse of(String code, String message, List<FieldIssue> details) {
        return new ErrorResponse(new Body(code, message, details, MDC.get(RequestIdFilter.MDC_KEY)));
    }

    public static ErrorResponse of(String code, String message) {
        return of(code, message, List.of());
    }
}
