package com.weatheralert.common.messaging;

/** Names of headers and logging keys used for tracing (architecture.md §9). */
public final class MessageHeaders {

    /** HTTP header carrying the correlation id between client, gateway and services. */
    public static final String HTTP_CORRELATION_ID = "X-Correlation-Id";

    /** AMQP message header carrying the correlation id between services. */
    public static final String AMQP_CORRELATION_ID = "x-correlation-id";

    /** SLF4J MDC key. The log pattern prints it with {@code %X{correlationId}}. */
    public static final String MDC_CORRELATION_ID = "correlationId";

    private MessageHeaders() {
    }
}
