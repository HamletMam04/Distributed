package com.weatheralert.subscription.web;

import com.weatheralert.common.messaging.MessageHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Puts the request's correlation id into the logging MDC for the duration of the request (architecture.md §9).
 *
 * <ul>
 *   <li>Takes {@code X-Correlation-Id} from the request (the gateway sets it), or generates one.</li>
 *   <li>Echoes it in the response, so a client can quote it when reporting a problem.</li>
 *   <li>RuleEventPublisher copies it from the MDC into the AMQP message, so the trace continues
 *       into other services.</li>
 * </ul>
 * A header value is accepted only if it looks like an id (letters, digits, '-', max 64 chars).
 * Otherwise a client could inject line breaks or huge strings into our logs.
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)}: runs before every other filter, so their log lines carry the id too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(MessageHeaders.HTTP_CORRELATION_ID);
        String correlationId = (incoming != null && SAFE_ID.matcher(incoming).matches())
                ? incoming
                : UUID.randomUUID().toString();

        MDC.put(MessageHeaders.MDC_CORRELATION_ID, correlationId);
        response.setHeader(MessageHeaders.HTTP_CORRELATION_ID, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            // Tomcat reuses threads. Remove the id so the next request on this thread does not inherit it.
            MDC.remove(MessageHeaders.MDC_CORRELATION_ID);
        }
    }
}
