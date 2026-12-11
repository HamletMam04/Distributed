package com.weatheralert.poller.resilience;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;
import com.weatheralert.poller.port.WeatherProvider;
import com.weatheralert.poller.port.WeatherUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;

import static com.weatheralert.poller.Fixtures.BERLIN;
import static com.weatheralert.poller.Fixtures.MILD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The decorator with the REAL Resilience4j settings from ResilienceConfig, except that the retry waits 1 ms
 * instead of 500 ms so the test is fast. The delegate is a scripted fake that counts its calls.
 */
class ResilientWeatherProviderTest {

    /** Returns or throws the queued outcomes in order; afterwards always succeeds. Counts calls. */
    static class ScriptedProvider implements WeatherProvider {
        final Deque<RuntimeException> failures = new ArrayDeque<>();
        int calls;

        ScriptedProvider failing(RuntimeException... errors) {
            failures.addAll(java.util.List.of(errors));
            return this;
        }

        @Override
        public WeatherSnapshot currentWeather(GeoLocation location) {
            calls++;
            RuntimeException next = failures.poll();
            if (next != null) {
                throw next;
            }
            return MILD;
        }
    }

    private final Retry fastRetry = Retry.of("test", RetryConfig.from(ResilienceConfig.retryConfig())
            .waitDuration(Duration.ofMillis(1)).build());
    private final CircuitBreaker breaker = CircuitBreaker.of("test", ResilienceConfig.circuitBreakerConfig());

    private static HttpServerErrorException serverError() {
        return HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "down", null, null, null);
    }

    @Test
    void transientFailuresAreRetriedUntilSuccess() {
        ScriptedProvider provider = new ScriptedProvider().failing(serverError(), new ResourceAccessException("timeout"));

        WeatherSnapshot result = new ResilientWeatherProvider(provider, breaker, fastRetry).currentWeather(BERLIN);

        assertThat(result).isEqualTo(MILD);
        assertThat(provider.calls).isEqualTo(3);
    }

    @Test
    void afterThreeAttemptsTheFailureBecomesWeatherUnavailable() {
        ScriptedProvider provider = new ScriptedProvider().failing(serverError(), serverError(), serverError());

        assertThatThrownBy(() -> new ResilientWeatherProvider(provider, breaker, fastRetry).currentWeather(BERLIN))
                .isInstanceOf(WeatherUnavailableException.class)
                .hasCauseInstanceOf(HttpServerErrorException.class);
        assertThat(provider.calls).isEqualTo(3);
    }

    @Test
    void badRequestIsNotRetriedAndNotCountedByTheBreaker() {
        ScriptedProvider provider = new ScriptedProvider().failing(
                HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "bad", null, null, null));

        assertThatThrownBy(() -> new ResilientWeatherProvider(provider, breaker, fastRetry).currentWeather(BERLIN))
                .isInstanceOf(WeatherUnavailableException.class);
        assertThat(provider.calls).isEqualTo(1);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void breakerOpensAfterRepeatedFailuresAndThenNoCallIsMade() {
        ScriptedProvider provider = new ScriptedProvider();
        for (int i = 0; i < 15; i++) {
            provider.failing(serverError());
        }
        ResilientWeatherProvider resilient = new ResilientWeatherProvider(provider, breaker, fastRetry);

        // 5 retry sequences of 3 attempts = 5 recorded failures = the minimum number of calls, 100 % failed.
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> resilient.currentWeather(BERLIN)).isInstanceOf(WeatherUnavailableException.class);
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(5);   // one per sequence, not 15
        int callsBefore = provider.calls;

        assertThatThrownBy(() -> resilient.currentWeather(BERLIN))
                .isInstanceOf(WeatherUnavailableException.class)
                .hasMessageContaining("circuit breaker is open")
                .hasCauseInstanceOf(CallNotPermittedException.class);
        assertThat(provider.calls).isEqualTo(callsBefore);   // failed fast: Open-Meteo was not called
    }

    @Test
    void halfOpenTrialCallsCloseTheBreakerWhenTheRemoteRecovers() {
        CircuitBreaker quick = CircuitBreaker.of("quick", CircuitBreakerConfig.from(ResilienceConfig.circuitBreakerConfig())
                .waitDurationInOpenState(Duration.ofMillis(50)).build());
        quick.transitionToOpenState();
        ScriptedProvider healthy = new ScriptedProvider();
        ResilientWeatherProvider resilient = new ResilientWeatherProvider(healthy, quick, fastRetry);

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertThat(quick.tryAcquirePermission()).isTrue());   // 50 ms passed → half-open
        quick.releasePermission();
        for (int i = 0; i < 3; i++) {
            resilient.currentWeather(BERLIN);   // the 3 permitted trial calls succeed
        }

        assertThat(quick.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
