package com.weatheralert.evaluator;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.message.WeatherReadingMessage;

import java.time.Instant;
import java.util.UUID;

/**
 * Builders for test messages, so each test states only what matters to it.
 * Defaults: user "alice", city "berlin", TEMPERATURE_ABOVE 30 °C, channel CONSOLE, active.
 */
public final class TestData {

    public static final Instant NOW = Instant.parse("2026-07-14T13:05:00Z");
    public static final Instant OBSERVED = Instant.parse("2026-07-14T13:00:00Z");

    private TestData() {
    }

    public static RuleChangedEvent created(UUID ruleId) {
        return event(RuleChangeType.CREATED, ruleId, 0, "berlin", Condition.TEMPERATURE_ABOVE, 30.0, true);
    }

    public static RuleChangedEvent event(RuleChangeType type, UUID ruleId, long version, String cityKey,
                                         Condition condition, double threshold, boolean active) {
        return new RuleChangedEvent(UUID.randomUUID(), type, ruleId, version, "alice", cityKey, condition,
                threshold, ChannelType.CONSOLE, null, active, NOW);
    }

    public static RuleChangedEvent withChannel(RuleChangedEvent e, RuleChangeType type, long version,
                                               ChannelType channel, String target) {
        return new RuleChangedEvent(UUID.randomUUID(), type, e.ruleId(), version, e.userId(), e.cityKey(),
                e.condition(), e.threshold(), channel, target, e.active(), NOW);
    }

    /** A Berlin reading with the given temperature; the other values are harmless defaults. */
    public static WeatherReadingMessage reading(double temperatureC) {
        return reading(UUID.randomUUID(), "berlin", temperatureC);
    }

    public static WeatherReadingMessage reading(UUID messageId, String cityKey, double temperatureC) {
        return new WeatherReadingMessage(messageId, cityKey, "Berlin", 52.52, 13.41,
                temperatureC, 12.0, 0.4, 55.0, OBSERVED, NOW);
    }
}
