package com.weatheralert.subscription.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Time is injected instead of calling {@code Instant.now()} directly. Unit tests pass a
 * {@code Clock.fixed(...)} and can then assert exact timestamps.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
