package com.weatheralert.poller.adapter.openmeteo;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;
import com.weatheralert.poller.port.WeatherProvider;
import com.weatheralert.poller.port.WeatherUnavailableException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * ADAPTER pattern (design-patterns.md §2.3): makes Open-Meteo's forecast API look like our
 * {@link WeatherProvider} port. It does the HTTP call and translates their JSON into {@link WeatherSnapshot}.
 *
 * <p>No retry or circuit breaker here: one class, one job. ResilientWeatherProvider wraps this class
 * (Decorator) and adds them.
 *
 * <p>Errors: HTTP and I/O problems are thrown by RestClient as they are (the decorator decides which ones
 * to retry). An answer that we cannot use (missing fields) → {@link WeatherUnavailableException}.
 */
@Component
public class OpenMeteoWeatherAdapter implements WeatherProvider {

    /** The four current values we need, in Open-Meteo's default units: °C, %, mm, km/h. */
    static final String CURRENT_FIELDS = "temperature_2m,relative_humidity_2m,precipitation,wind_speed_10m";

    private final RestClient restClient;

    public OpenMeteoWeatherAdapter(@Qualifier("openMeteoForecastClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /** GET /v1/forecast?latitude=..&longitude=..&current=...&timezone=UTC */
    @Override
    public WeatherSnapshot currentWeather(GeoLocation location) {
        OpenMeteoForecastResponse response = restClient.get()
                .uri(uri -> uri.path("/v1/forecast")
                        .queryParam("latitude", location.latitude())
                        .queryParam("longitude", location.longitude())
                        .queryParam("current", CURRENT_FIELDS)
                        // Makes current.time UTC. Without it the time would be GMT as well, but explicit is safer.
                        .queryParam("timezone", "UTC")
                        .build())
                .retrieve()                                   // 4xx/5xx → HttpClientErrorException / HttpServerErrorException
                .body(OpenMeteoForecastResponse.class);       // JSON → record via Jackson
        return toSnapshot(response);
    }

    /** Their JSON → our model. Static and package-visible so the mapping can be unit-tested without HTTP. */
    static WeatherSnapshot toSnapshot(OpenMeteoForecastResponse response) {
        if (response == null || response.current() == null) {
            throw new WeatherUnavailableException("Open-Meteo answer has no 'current' block");
        }
        OpenMeteoForecastResponse.Current c = response.current();
        if (c.time() == null || c.temperature() == null || c.relativeHumidity() == null
                || c.precipitation() == null || c.windSpeed() == null) {
            throw new WeatherUnavailableException("Open-Meteo answer is incomplete: " + c);
        }
        try {
            return new WeatherSnapshot(
                    c.temperature(),
                    c.windSpeed(),
                    c.precipitation(),
                    c.relativeHumidity(),
                    // "2026-07-14T13:00" has no zone; we asked for UTC, so we attach UTC here.
                    LocalDateTime.parse(c.time()).toInstant(ZoneOffset.UTC));
        } catch (DateTimeParseException e) {
            throw new WeatherUnavailableException("Open-Meteo time not understood: " + c.time(), e);
        }
    }
}
