package com.weatheralert.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

/**
 * Where the services live: {@code gateway.services.*} in application.yml. In Compose these are Docker DNS
 * names (http://subscription-api:8081), in tests WireMock URLs. The same jar works everywhere.
 */
@ConfigurationProperties(prefix = "gateway.services")
public record ServiceUrlsProperties(URI subscriptionApi, URI weatherPoller, URI alertEvaluator, URI notifier) {
}
