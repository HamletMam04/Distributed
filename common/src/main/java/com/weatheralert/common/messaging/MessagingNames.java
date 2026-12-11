package com.weatheralert.common.messaging;

import java.util.Locale;

/**
 * Every RabbitMQ name used by the system, in one place (architecture.md §6.1).
 *
 * <p>Producer and consumer refer to the same constant, so a typo becomes a compile error instead
 * of a message that silently goes nowhere.
 *
 * <p>Naming rules: exchanges are named after WHAT is published, queues after WHO consumes.
 */
public final class MessagingNames {

    // --- Exchanges (all "topic" except the dead-letter exchange, which is "direct") ---
    public static final String RULES_EXCHANGE = "subscription.rules";
    public static final String READINGS_EXCHANGE = "weather.readings";
    public static final String ALERTS_EXCHANGE = "weather.alerts";
    public static final String DEAD_LETTER_EXCHANGE = "weather.dlx";

    // --- Queues ---
    public static final String EVALUATOR_RULES_QUEUE = "alert-evaluator.rules";
    public static final String EVALUATOR_READINGS_QUEUE = "alert-evaluator.readings";
    public static final String NOTIFIER_ALERTS_QUEUE = "notifier.alerts";

    // --- Binding keys (patterns a queue subscribes with; "*" = exactly one word, "#" = zero or more) ---
    public static final String ALL_RULE_EVENTS = "rule.*";
    public static final String ALL_READINGS = "reading.#";
    public static final String ALL_ALERTS = "alert.#";

    private MessagingNames() {
        // constants only, never instantiated
    }

    /**
     * Routing key of a reading: {@code "Berlin"} → {@code "reading.berlin"},
     * {@code "St. Louis"} → {@code "reading.st-louis"}.
     *
     * <p>Every run of characters other than a-z/0-9 becomes one "-". A "." inside a city name would
     * otherwise split the key into extra words and break bindings such as {@code reading.berlin}.
     */
    public static String readingKey(String cityKey) {
        String slug = cityKey.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return "reading." + slug;
    }

    /** Dead-letter queue of a queue: {@code "notifier.alerts"} → {@code "notifier.alerts.dlq"}. */
    public static String dlq(String queue) {
        return queue + ".dlq";
    }
}
