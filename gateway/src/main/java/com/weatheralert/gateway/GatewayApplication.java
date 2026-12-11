package com.weatheralert.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * API GATEWAY (design-patterns.md §2.1): the single entry point of the system on port 8080.
 *
 * <p>Clients see ONE host. The gateway forwards {@code /api/**} to the service that owns the path, adds a
 * correlation id to every request, and does NOT forward {@code /internal/**}. No database, no RabbitMQ:
 * it only routes.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
