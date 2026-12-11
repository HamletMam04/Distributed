package com.weatheralert.poller.resilience;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;
import com.weatheralert.poller.port.WeatherProvider;
import com.weatheralert.poller.port.WeatherUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * DECORATOR pattern (design-patterns.md B1) + RETRY / CIRCUIT BREAKER (§2.7).
 *
 * <p>Implements the same {@link WeatherProvider} interface as the adapter it wraps, and adds behaviour
 * around each call. PollingService cannot tell the difference: it just asks a WeatherProvider.
 *
 * <p>{@code @Primary}: two beans implement WeatherProvider (this one and the adapter). Wherever Spring must
 * choose ONE WeatherProvider, it takes this one. The constructor asks for the adapter by its bean name, so
 * this decorator never receives itself.
 *
 * <p><b>Order: CircuitBreaker( Retry( call ) )</b>. The breaker sees one result per complete retry
 * sequence: three failed attempts count as ONE failure. With the opposite order, one bad minute would count
 * three times and open the breaker too early.
 */
@Primary
@Component
public class ResilientWeatherProvider implements WeatherProvider {

    private final WeatherProvider delegate;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    /**
     * {@code @Qualifier("openMeteoWeatherAdapter")}: the bean NAME of the adapter (class name, first letter
     * lower-case). Without it Spring would offer the @Primary bean, i.e. this class, which cannot be created
     * from itself. The parameter type is the interface, so unit tests can wrap any fake WeatherProvider.
     */
    public ResilientWeatherProvider(@Qualifier("openMeteoWeatherAdapter") WeatherProvider delegate,
                                    @Qualifier("openMeteoCircuitBreaker") CircuitBreaker circuitBreaker,
                                    @Qualifier("openMeteoRetry") Retry retry) {
        this.delegate = delegate;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
    }

    @Override
    public WeatherSnapshot currentWeather(GeoLocation location) {
        Supplier<WeatherSnapshot> call = () -> delegate.currentWeather(location);
        Supplier<WeatherSnapshot> withRetry = Retry.decorateSupplier(retry, call);
        Supplier<WeatherSnapshot> withBreaker = CircuitBreaker.decorateSupplier(circuitBreaker, withRetry);
        try {
            return withBreaker.get();
        } catch (CallNotPermittedException e) {
            // Breaker is OPEN: no call was made at all. Failing in microseconds instead of waiting for timeouts.
            throw new WeatherUnavailableException("Open-Meteo circuit breaker is open, skipping " + location.resolvedName(), e);
        } catch (WeatherUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new WeatherUnavailableException("Open-Meteo failed for " + location.resolvedName() + ": " + e.getMessage(), e);
        }
    }
}
