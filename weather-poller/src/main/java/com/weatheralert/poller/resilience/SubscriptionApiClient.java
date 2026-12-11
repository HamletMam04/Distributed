package com.weatheralert.poller.resilience;

import com.weatheralert.poller.port.ActiveCitySource;
import com.weatheralert.poller.service.TrackedCityService;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * Which cities to poll: asks subscription-api ({@code GET /internal/cities}) with RETRY + CIRCUIT BREAKER,
 * and falls back to the poller's own last-known list when that fails (FR-08, architecture.md §5 row 3).
 *
 * <p>Why REST here and events for the evaluator: the poller needs only a list of names, once per cycle,
 * and has a sensible fallback. The evaluator needs complete rules for every reading (ADR-04).
 *
 * <p>{@link #activeCityKeys} never throws: a poll cycle with yesterday's city list is better than none.
 */
@Component
public class SubscriptionApiClient implements ActiveCitySource {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionApiClient.class);

    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TrackedCityService trackedCities;

    public SubscriptionApiClient(@Qualifier("subscriptionApiRestClient") RestClient restClient,
                                 @Qualifier("subscriptionApiCircuitBreaker") CircuitBreaker circuitBreaker,
                                 @Qualifier("subscriptionApiRetry") Retry retry,
                                 TrackedCityService trackedCities) {
        this.restClient = restClient;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
        this.trackedCities = trackedCities;
    }

    @Override
    public List<String> activeCityKeys() {
        Supplier<String[]> call = () -> restClient.get().uri("/internal/cities").retrieve().body(String[].class);
        Supplier<String[]> resilient = CircuitBreaker.decorateSupplier(circuitBreaker, Retry.decorateSupplier(retry, call));
        try {
            String[] answer = resilient.get();
            List<String> keys = answer == null ? List.of() : Arrays.asList(answer);
            return trackedCities.recordActive(keys);
        } catch (RuntimeException e) {
            return fallback(e);
        }
    }

    /** Includes CallNotPermittedException (breaker open): then no HTTP call was made at all. */
    private List<String> fallback(RuntimeException cause) {
        List<String> lastKnown = trackedCities.recentlyActive();
        log.warn("subscription-api unavailable ({}: {}). Using last known city list: {}",
                cause.getClass().getSimpleName(), cause.getMessage(), lastKnown);
        return lastKnown;
    }
}
