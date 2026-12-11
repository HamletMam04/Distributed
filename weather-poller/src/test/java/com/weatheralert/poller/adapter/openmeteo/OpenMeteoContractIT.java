package com.weatheralert.poller.adapter.openmeteo;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract test against the REAL Open-Meteo API (architecture.md §11).
 *
 * <p>Every other test uses recorded or hand-written Open-Meteo JSON. Those tests prove that our adapters
 * read THAT JSON correctly, but not that Open-Meteo still sends it. This test asks the real service and
 * checks that our adapters still understand the answer (field names, units, shape).
 *
 * <p>Switched OFF by default: it needs the Internet, and a test that fails because someone else's server is
 * slow would make the normal build unreliable. Run it on purpose:
 * <pre>
 * mvn -B -pl weather-poller -am verify -Dexternal=true -Dit.test=OpenMeteoContractIT -Dfailsafe.failIfNoSpecifiedTests=false
 * </pre>
 * Maven passes {@code -Dexternal=true} on to the test JVM as a system property, which enables the class.
 *
 * <p>The assertions are about SHAPE and plausible RANGES, never exact values: real weather changes.
 * Only a city name and coordinates are sent; no user data.
 */
@Tag("external")
@EnabledIfSystemProperty(named = "external", matches = "true")
class OpenMeteoContractIT {

    private final OpenMeteoGeocodingAdapter geocoding = new OpenMeteoGeocodingAdapter(
            RestClient.builder().baseUrl("https://geocoding-api.open-meteo.com").build());
    private final OpenMeteoWeatherAdapter weather = new OpenMeteoWeatherAdapter(
            RestClient.builder().baseUrl("https://api.open-meteo.com").build());

    @Test
    void geocodingStillFindsBerlinInGermany() {
        Optional<GeoLocation> berlin = geocoding.locate("berlin");

        assertThat(berlin).isPresent();
        assertThat(berlin.get().resolvedName()).isEqualTo("Berlin");
        assertThat(berlin.get().countryCode()).isEqualTo("DE");
        assertThat(berlin.get().latitude()).isBetween(52.0, 53.0);
        assertThat(berlin.get().longitude()).isBetween(13.0, 14.0);
    }

    @Test
    void forecastStillHasEveryFieldTheAdapterReads() {
        GeoLocation berlin = new GeoLocation("Berlin", "DE", 52.52437, 13.41053);

        WeatherSnapshot now = weather.currentWeather(berlin);

        // Plausible for anywhere on Earth; the point is that the values ARRIVED and were parsed.
        assertThat(now.temperatureC()).isBetween(-60.0, 60.0);
        assertThat(now.windSpeedKmh()).isBetween(0.0, 400.0);
        assertThat(now.precipitationMm()).isBetween(0.0, 500.0);
        // "current" is the latest 15-minute value, so it cannot be more than a few hours old.
        assertThat(now.observedAt()).isAfter(Instant.now().minus(3, ChronoUnit.HOURS));
    }
}
