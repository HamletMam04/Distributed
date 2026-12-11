package com.weatheralert.gateway.filter;

import com.weatheralert.common.messaging.MessageHeaders;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Gateway filters for the correlation id (architecture.md §9, NFR-05). The trace of a user request STARTS
 * here: the gateway is the first of our components to see it.
 *
 * <ul>
 *   <li>{@link #ensureCorrelationId()} (BEFORE forwarding): keep the client's {@code X-Correlation-Id} if it
 *       looks like an id, otherwise create a UUID, and send it on to the service.</li>
 *   <li>{@link #echoCorrelationId()} (AFTER the answer): return the same id to the client, who can quote it
 *       when reporting a problem.</li>
 * </ul>
 *
 * <p>The id is also kept in a request ATTRIBUTE. Attributes live on the underlying servlet request, so the
 * "after" filter sees the value the "before" filter chose, even though the before filter built a new
 * ServerRequest object.
 *
 * <p>Gateway Server MVC filters are plain Java functions: before = {@code Function<ServerRequest, ServerRequest>},
 * after = {@code BiFunction<ServerRequest, ServerResponse, ServerResponse>}.
 */
public final class CorrelationIdFilterFunctions {

    /** Request attribute holding the chosen id (public: the 503 error answer reads it too). */
    public static final String ATTRIBUTE = CorrelationIdFilterFunctions.class.getName() + ".id";

    /** Same rule as subscription-api: letters, digits, '-', at most 64. Anything else could pollute logs. */
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private CorrelationIdFilterFunctions() {
    }

    public static Function<ServerRequest, ServerRequest> ensureCorrelationId() {
        return request -> {
            String incoming = request.headers().firstHeader(MessageHeaders.HTTP_CORRELATION_ID);
            String id = (incoming != null && SAFE_ID.matcher(incoming).matches())
                    ? incoming
                    : UUID.randomUUID().toString();
            request.attributes().put(ATTRIBUTE, id);
            // ServerRequest is immutable: build a copy with the header REPLACED (an unsafe incoming value is dropped).
            return ServerRequest.from(request)
                    .headers(headers -> headers.set(MessageHeaders.HTTP_CORRELATION_ID, id))
                    .build();
        };
    }

    public static BiFunction<ServerRequest, ServerResponse, ServerResponse> echoCorrelationId() {
        return (request, response) -> {
            Object id = request.attributes().get(ATTRIBUTE);
            // A response the gateway built ITSELF (the 503 error answer) already carries the header, and its
            // headers are read-only: set() would throw. Proxied answers from a service have editable headers.
            if (id != null && !response.headers().containsKey(MessageHeaders.HTTP_CORRELATION_ID)) {
                response.headers().set(MessageHeaders.HTTP_CORRELATION_ID, id.toString());
            }
            return response;
        };
    }
}
