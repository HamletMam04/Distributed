package com.weatheralert.common.message;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by weather-poller on exchange {@code weather.readings}: one snapshot of current weather
 * for one city.
 *
 * @param messageId    unique id of this reading (also the poller's DB primary key); used by the
 *                     evaluator to build a deterministic alert id
 * @param cityKey      normalised city name, used to match rules (e.g. "berlin")
 * @param resolvedName display name returned by geocoding (e.g. "Berlin")
 * @param observedAt   time of the measurement according to Open-Meteo
 * @param polledAt     time the poller fetched it
 */
public record WeatherReadingMessage(
        UUID messageId,
        String cityKey,
        String resolvedName,
        double latitude,
        double longitude,
        double temperatureC,
        double windSpeedKmh,
        double precipitationMm,
        double humidityPct,
        Instant observedAt,
        Instant polledAt) {
}
