package com.weatheralert.poller.adapter.openmeteo;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.port.GeocodingProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Optional;

/**
 * ADAPTER: Open-Meteo's geocoding API as our {@link GeocodingProvider} port.
 *
 * <p>Called at most once per city (the result is cached in {@code tracked_city}), so it gets no retry or
 * circuit breaker. If it fails, the city is simply tried again in the next cycle.
 *
 * <p>Takes the FIRST match ({@code count=1}). "Paris" therefore means Paris, France, not Paris, Texas
 * (known limitation, architecture.md §13).
 */
@Component
public class OpenMeteoGeocodingAdapter implements GeocodingProvider {

    private final RestClient restClient;

    public OpenMeteoGeocodingAdapter(@Qualifier("openMeteoGeocodingClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /** GET /v1/search?name=..&count=1&language=en&format=json. The URI builder encodes spaces ("new york"). */
    @Override
    public Optional<GeoLocation> locate(String cityName) {
        OpenMeteoGeocodingResponse response = restClient.get()
                .uri(uri -> uri.path("/v1/search")
                        .queryParam("name", cityName)
                        .queryParam("count", 1)
                        .queryParam("language", "en")
                        .queryParam("format", "json")
                        .build())
                .retrieve()
                .body(OpenMeteoGeocodingResponse.class);
        return toLocation(response);
    }

    static Optional<GeoLocation> toLocation(OpenMeteoGeocodingResponse response) {
        if (response == null || response.results() == null || response.results().isEmpty()) {
            return Optional.empty();
        }
        OpenMeteoGeocodingResponse.Result first = response.results().get(0);
        if (first.latitude() == null || first.longitude() == null) {
            return Optional.empty();
        }
        return Optional.of(new GeoLocation(first.name(), first.countryCode(), first.latitude(), first.longitude()));
    }
}
