package com.weatheralert.poller.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;

/**
 * RETRY + CIRCUIT BREAKER objects (design-patterns.md §2.7), built with Resilience4j's plain Java API.
 * One pair per remote system: {@code openMeteo} and {@code subscriptionApi}.
 *
 * <p><b>Retry</b> handles SHORT glitches: try again soon. <b>Circuit breaker</b> handles LONG outages:
 * after many failures, stop calling for a while and fail immediately ("open"), then let a few trial calls
 * through ("half-open") to see whether the remote side has recovered.
 *
 * <p>Both only react to {@link #isTransient transient} errors. A 400 Bad Request means OUR request is wrong;
 * repeating it cannot help, and it says nothing about the remote system's health.
 */
@Configuration
public class ResilienceConfig {

    /** Retry: 3 attempts in total, waiting 500 ms then 1 s (exponential, ×2). */
    static RetryConfig retryConfig() {
        return RetryConfig.custom()
                .maxAttempts(3)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofMillis(500), 2.0))
                .retryOnException(ResilienceConfig::isTransient)
                .build();
    }

    /**
     * Circuit breaker: looks at the last 10 calls; once at least 5 were made and 50 % or more failed, it
     * OPENS for 60 s. Then 3 trial calls decide: success → CLOSED, failure → OPEN again.
     * (Resilience4j's default minimum is 100 calls, which a poller with a few calls per cycle would never reach.)
     */
    static CircuitBreakerConfig circuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .permittedNumberOfCallsInHalfOpenState(3)
                .recordException(ResilienceConfig::isTransient)
                .build();
    }

    /**
     * Worth retrying / counts as "remote is unhealthy":
     * <ul>
     *   <li>{@link ResourceAccessException}: I/O problem: connection refused, timeout, DNS failure;</li>
     *   <li>{@link HttpServerErrorException}: HTTP 5xx, the server failed;</li>
     *   <li>{@link HttpClientErrorException.TooManyRequests}: HTTP 429, rate limit, try later.</li>
     * </ul>
     */
    public static boolean isTransient(Throwable error) {
        return error instanceof ResourceAccessException
                || error instanceof HttpServerErrorException
                || error instanceof HttpClientErrorException.TooManyRequests;
    }

    @Bean
    public Retry openMeteoRetry() {
        return Retry.of("openMeteo", retryConfig());
    }

    @Bean
    public CircuitBreaker openMeteoCircuitBreaker() {
        return CircuitBreaker.of("openMeteo", circuitBreakerConfig());
    }

    @Bean
    public Retry subscriptionApiRetry() {
        return Retry.of("subscriptionApi", retryConfig());
    }

    @Bean
    public CircuitBreaker subscriptionApiCircuitBreaker() {
        return CircuitBreaker.of("subscriptionApi", circuitBreakerConfig());
    }
}
