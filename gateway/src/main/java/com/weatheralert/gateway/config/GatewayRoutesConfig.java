package com.weatheralert.gateway.config;

import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.gateway.filter.CorrelationIdFilterFunctions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.net.URI;

import static com.weatheralert.gateway.filter.CorrelationIdFilterFunctions.echoCorrelationId;
import static com.weatheralert.gateway.filter.CorrelationIdFilterFunctions.ensureCorrelationId;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.web.servlet.function.RequestPredicates.path;

/**
 * The routing table (architecture.md §7.1), in Java so it is checked by the compiler and readable in one place:
 *
 * <pre>
 *   /api/rules/**          → subscription-api   (CRUD)
 *   /api/readings/**       → weather-poller     (read-only)
 *   /api/alerts/**         → alert-evaluator    (read-only)
 *   /api/notifications/**  → notifier           (read-only)
 *   /internal/**           → NOT routed: 404, unreachable from outside
 * </pre>
 *
 * Anything without a route gets Spring MVC's 404. So the protection of {@code /internal/**} is not a rule
 * that could be forgotten: it simply has no route.
 */
@Configuration
public class GatewayRoutesConfig {

    @Bean
    public RouterFunction<ServerResponse> rulesRoute(ServiceUrlsProperties services) {
        return proxy("rules", "/api/rules/**", services.subscriptionApi());
    }

    @Bean
    public RouterFunction<ServerResponse> readingsRoute(ServiceUrlsProperties services) {
        return proxy("readings", "/api/readings/**", services.weatherPoller());
    }

    @Bean
    public RouterFunction<ServerResponse> alertsRoute(ServiceUrlsProperties services) {
        return proxy("alerts", "/api/alerts/**", services.alertEvaluator());
    }

    @Bean
    public RouterFunction<ServerResponse> notificationsRoute(ServiceUrlsProperties services) {
        return proxy("notifications", "/api/notifications/**", services.notifier());
    }

    /**
     * One route: requests whose path matches {@code pathPattern} are forwarded, path and query unchanged, to
     * {@code target}. {@code /api/rules/**} also matches {@code /api/rules} itself ("**" = zero or more segments).
     *
     * <ul>
     *   <li>{@code route(id)}: the id appears in gateway logs and metrics.</li>
     *   <li>{@code http()}: the handler that performs the HTTP call to the target and copies the answer back.</li>
     *   <li>{@code before(uri(target))}: sets the target host; {@code before(ensureCorrelationId())} adds the header.</li>
     *   <li>{@code after(echoCorrelationId())}: adds the header to the answer for the client.</li>
     *   <li>{@code onError(ResourceAccessException)}: the service could not be reached (down, restarting,
     *       timeout) → 503 problem+json instead of a bare 500. The internal host name is NOT revealed.</li>
     * </ul>
     */
    private static RouterFunction<ServerResponse> proxy(String id, String pathPattern, URI target) {
        return route(id)
                .route(path(pathPattern), http())
                .before(uri(target))
                .before(ensureCorrelationId())
                .after(echoCorrelationId())
                .onError(ResourceAccessException.class, (error, request) -> serviceUnavailable(id, request))
                .build();
    }

    private static ServerResponse serviceUnavailable(String routeId, ServerRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The service behind '" + routeId + "' is not reachable right now. Please try again later.");
        ServerResponse.BodyBuilder answer = ServerResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        Object correlationId = request.attributes().get(CorrelationIdFilterFunctions.ATTRIBUTE);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
            answer.header(MessageHeaders.HTTP_CORRELATION_ID, correlationId.toString());
        }
        return answer.body(problem);
    }
}
