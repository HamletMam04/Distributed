package com.weatheralert.evaluator.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The current time comes from an injected {@link Clock}, not from {@code Instant.now()}.
 * Production uses the real UTC clock. Unit tests pass {@code Clock.fixed(...)}, so the
 * {@code triggeredAt} of an alert is predictable and can be asserted.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
