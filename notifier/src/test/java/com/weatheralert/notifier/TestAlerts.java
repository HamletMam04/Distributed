package com.weatheralert.notifier;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;

import java.time.Instant;
import java.util.UUID;

/** Test alerts. Default: alice, Berlin, temperature above 30 °C, actual 32.4. */
public final class TestAlerts {

    public static final Instant OBSERVED = Instant.parse("2026-07-14T13:00:00Z");
    public static final Instant NOW = Instant.parse("2026-07-14T13:05:00Z");

    private TestAlerts() {
    }

    public static AlertTriggeredMessage alert(ChannelType channel, String target) {
        return alert(Condition.TEMPERATURE_ABOVE, 30.0, 32.4, channel, target);
    }

    public static AlertTriggeredMessage alert(Condition condition, double threshold, double actual,
                                              ChannelType channel, String target) {
        return new AlertTriggeredMessage(UUID.randomUUID(), UUID.randomUUID(), "alice", "berlin", "Berlin",
                condition, threshold, actual, channel, target, OBSERVED, NOW);
    }
}
