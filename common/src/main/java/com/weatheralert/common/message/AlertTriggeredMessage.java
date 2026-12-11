package com.weatheralert.common.message;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Published by alert-evaluator on exchange {@code weather.alerts} when a rule's condition becomes true.
 *
 * <p>Self-contained on purpose: it includes {@code channel} and {@code channelTarget}, because the
 * notifier owns no rule data and must not read another service's database.
 *
 * @param alertId deterministic id (same rule + same reading ⇒ same id), the notifier's idempotency key
 */
public record AlertTriggeredMessage(
        UUID alertId,
        UUID ruleId,
        String userId,
        String cityKey,
        String resolvedName,
        Condition condition,
        double threshold,
        double actualValue,
        ChannelType channel,
        String channelTarget,
        Instant observedAt,
        Instant triggeredAt) {

    /**
     * {@code "alert.webhook.temperature_above"}. Kept next to the contract so the format is defined once.
     *
     * <p>Not serialised to JSON: Jackson serialises record components, and this is an ordinary method,
     * not a component.
     */
    public String routingKey() {
        return ("alert." + channel.name() + "." + condition.name()).toLowerCase(Locale.ROOT);
    }
}
