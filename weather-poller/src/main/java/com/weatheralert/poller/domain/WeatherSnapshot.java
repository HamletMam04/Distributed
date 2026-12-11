package com.weatheralert.poller.domain;

import java.time.Instant;

/**
 * Current weather at one place, in OUR model and units (°C, km/h, mm, %).
 * The Open-Meteo adapter translates its JSON into this record; nothing else knows Open-Meteo's field names.
 *
 * @param observedAt time of the measurement according to the provider (not the time we asked)
 */
public record WeatherSnapshot(double temperatureC, double windSpeedKmh, double precipitationMm,
                              double humidityPct, Instant observedAt) {
}
