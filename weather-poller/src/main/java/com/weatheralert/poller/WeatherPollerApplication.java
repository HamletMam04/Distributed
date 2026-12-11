package com.weatheralert.poller;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * weather-poller: gets weather data from the outside world (architecture.md §3, UC-05).
 *
 * <ul>
 *   <li>{@code @EnableScheduling}: switches on {@code @Scheduled} methods (WeatherPollingJob).</li>
 *   <li>{@code @ConfigurationPropertiesScan}: finds the {@code @ConfigurationProperties} records in this
 *       package tree (PollerProperties, OpenMeteoProperties) and binds them from application.yml.</li>
 * </ul>
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class WeatherPollerApplication {

    public static void main(String[] args) {
        SpringApplication.run(WeatherPollerApplication.class, args);
    }
}
