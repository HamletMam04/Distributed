package com.weatheralert.evaluator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * alert-evaluator: decides WHETHER something must be notified (architecture.md §3).
 *
 * <ul>
 *   <li>Consumes {@code RuleChangedEvent}s and keeps a local copy of every rule (the "replica").</li>
 *   <li>Consumes {@code WeatherReadingMessage}s, evaluates the matching rules, and publishes an
 *       {@code AlertTriggeredMessage} when a condition BECOMES true (edge trigger).</li>
 *   <li>Answers {@code GET /api/alerts?userId=...} (alert history).</li>
 * </ul>
 *
 * <p>{@code @SpringBootApplication} scans this package and all sub-packages for components.
 */
@SpringBootApplication
public class AlertEvaluatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(AlertEvaluatorApplication.class, args);
    }
}
