package com.weatheralert.subscription.web;

import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.subscription.service.RuleNotFoundException;
import org.slf4j.MDC;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;
import java.util.TreeMap;

/**
 * Turns exceptions into RFC 7807 "problem details" ({@code application/problem+json}), architecture.md §7.3.
 *
 * <p>Extending {@link ResponseEntityExceptionHandler} gives correct ProblemDetail responses for all
 * standard Spring MVC errors: malformed JSON → 400, unknown enum value → 400, missing
 * {@code ?userId} → 400, wrong HTTP method → 405, and so on. We only add:
 * <ul>
 *   <li>our own exceptions (404 not found, 409 concurrent update)</li>
 *   <li>an {@code errors} map for validation failures: {@code {"channelTarget": "must be ..."}}</li>
 *   <li>the {@code correlationId} in every problem, so a client can quote it</li>
 * </ul>
 * Example:
 * <pre>{@code
 * { "type": "about:blank", "title": "Bad Request", "status": 400,
 *   "detail": "Invalid request content.", "instance": "/api/rules",
 *   "errors": { "channelTarget": "must be an absolute http(s) URL for channel WEBHOOK" },
 *   "correlationId": "6f1c..." }
 * }</pre>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(RuleNotFoundException.class)
    public ProblemDetail handleNotFound(RuleNotFoundException ex) {
        return withCorrelationId(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage()));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConflict(OptimisticLockingFailureException ex) {
        return withCorrelationId(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The rule was modified concurrently. Reload it and try again."));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        // TreeMap: sorted keys give stable, readable output. If one field has several errors, keep the first.
        Map<String, String> errors = new TreeMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        ex.getBody().setProperty("errors", errors);
        return super.handleMethodArgumentNotValid(ex, headers, status, request);
    }

    /** Every response built by the base class passes through here. We add the correlation id once, centrally. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            withCorrelationId(problem);
        }
        return response;
    }

    private static ProblemDetail withCorrelationId(ProblemDetail problem) {
        String correlationId = MDC.get(MessageHeaders.MDC_CORRELATION_ID);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }
        return problem;
    }
}
