package com.weatheralert.poller;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Shared test data. The JSON files in src/test/resources/openmeteo are REAL Open-Meteo answers (recorded 2026-12-11). */
public final class Fixtures {

    public static final Instant NOW = Instant.parse("2026-12-11T16:05:00Z");
    public static final GeoLocation BERLIN = new GeoLocation("Berlin", "DE", 52.52437, 13.41053);
    public static final WeatherSnapshot MILD = new WeatherSnapshot(3.1, 11.0, 0.1, 90, Instant.parse("2026-12-11T16:00:00Z"));

    private Fixtures() {
    }

    /** Contents of a file under src/test/resources/openmeteo. */
    public static String json(String name) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/openmeteo/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
