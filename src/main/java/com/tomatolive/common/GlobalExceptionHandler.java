package com.tomatolive.common;

import com.tomatolive.common.ErrorResponse.FieldIssue;
import java.sql.SQLException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String INVALID_DATA_STATES = "22";

    @ExceptionHandler
    ResponseEntity<Object> handle(ApiException ex) {
        return json(ex.status())
                .body(ErrorResponse.of(ex.code(), ex.getMessage(), ex.details()));
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class,
            QueryTimeoutException.class})
    ResponseEntity<Object> handleStoreDown(Exception ex) {
        log.error("PostgreSQL or Redis unavailable", ex);
        return json(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of("SERVICE_UNAVAILABLE", "Temporarily unavailable, please retry"));
    }

    @ExceptionHandler
    ResponseEntity<Object> handleRejectedByDatabase(DataIntegrityViolationException ex) {
        if (ex.getMostSpecificCause() instanceof SQLException cause && cause.getSQLState() != null
                && cause.getSQLState().startsWith(INVALID_DATA_STATES)) {
            return json(HttpStatus.BAD_REQUEST)
                    .body(ErrorResponse.of("MALFORMED_REQUEST", "A value cannot be stored, for example a null character"));
        }
        return handleUnexpected(ex);
    }

    @ExceptionHandler
    void handleAccessDenied(AccessDeniedException ex) {
        throw ex;
    }

    @ExceptionHandler
    ResponseEntity<Object> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return json(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of("INTERNAL_ERROR", "Something went wrong"));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldIssue> details = ex.getFieldErrors().stream()
                .map(error -> new FieldIssue(toSnakeCase(error.getField()), error.getDefaultMessage()))
                .toList();
        return json(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("VALIDATION_FAILED", "Request validation failed", details));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return json(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("MALFORMED_REQUEST", "Body is missing, is not valid JSON, or has a wrong type"));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return json(status).headers(headers).body(forStatus(status.value()));
    }

    private static ResponseEntity.BodyBuilder json(HttpStatusCode status) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
    }

    static ErrorResponse forStatus(int value) {
        HttpStatus status = HttpStatus.resolve(value);
        return status == null || status.is5xxServerError()
                ? ErrorResponse.of("INTERNAL_ERROR", "Something went wrong")
                : ErrorResponse.of(status.name(), status.getReasonPhrase());
    }

    private static String toSnakeCase(String field) {
        return field.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }
}
