package com.weatheralert.poller.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings under {@code openmeteo.*}. The base URLs are configurable so that tests and the acceptance
 * environment can point them at WireMock instead of the real API (architecture.md §8).
 */
@ConfigurationProperties(prefix = "openmeteo")
public record OpenMeteoProperties(String forecastBaseUrl, String geocodingBaseUrl,
                                  Duration connectTimeout, Duration readTimeout) {
}
