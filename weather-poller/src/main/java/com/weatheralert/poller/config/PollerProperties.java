package com.weatheralert.poller.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings under {@code poller.*} in application.yml, bound into a typed record at start-up.
 * A typo in a value (e.g. "10 minutes" instead of "PT10M") fails at start-up, not at first use.
 *
 * <p>{@code poller.interval} and {@code poller.initial-delay} are read directly by {@code @Scheduled}
 * (WeatherPollingJob) and are therefore not repeated here.
 *
 * @param fallbackMaxAge  how old a "last seen active" city may be and still be polled when
 *                        subscription-api is unreachable (FR-08)
 * @param subscriptionApi where and how to call subscription-api
 */
@ConfigurationProperties(prefix = "poller")
public record PollerProperties(Duration fallbackMaxAge, SubscriptionApi subscriptionApi) {

    public record SubscriptionApi(String baseUrl, Duration connectTimeout, Duration readTimeout) {
    }
}
