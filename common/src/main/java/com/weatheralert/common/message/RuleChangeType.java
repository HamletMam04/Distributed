package com.weatheralert.common.message;

import java.util.Locale;

/** What happened to a rule. Also decides the AMQP routing key of the event. */
public enum RuleChangeType {
    CREATED,
    UPDATED,
    DELETED;

    /** {@code CREATED} → {@code "rule.created"}. Locale.ROOT avoids surprises such as the Turkish dotless i. */
    public String routingKey() {
        return "rule." + name().toLowerCase(Locale.ROOT);
    }
}
