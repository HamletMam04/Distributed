package com.weatheralert.evaluator.persistence;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One fired alert: "rule R fired for reading X". History for {@code GET /api/alerts}.
 *
 * <p>Immutable after creation (no setters, no update methods). The rule's fields are copied, not
 * referenced: the alert must still show "threshold 30" after the user changes the rule to 35.
 */
@Entity
@Table(name = "triggered_alert")
public class TriggeredAlert {

    /** Deterministic, see {@code AlertIdGenerator}. Same rule + same reading ⇒ same id. */
    @Id
    @Column(name = "alert_id")
    private UUID alertId;

    @Column(name = "rule_id", nullable = false)
    private UUID ruleId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "city_key", nullable = false)
    private String cityKey;

    @Column(name = "resolved_name")
    private String resolvedName;

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_type", nullable = false)
    private Condition condition;

    @Column(nullable = false)
    private double threshold;

    @Column(name = "actual_value", nullable = false)
    private double actualValue;

    @Column(name = "reading_message_id", nullable = false)
    private UUID readingMessageId;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(name = "triggered_at", nullable = false)
    private Instant triggeredAt;

    protected TriggeredAlert() {
    }

    public TriggeredAlert(UUID alertId, RuleReplica rule, WeatherReadingMessage reading,
                          double actualValue, Instant triggeredAt) {
        this.alertId = alertId;
        this.ruleId = rule.getRuleId();
        this.userId = rule.getUserId();
        this.cityKey = rule.getCityKey();
        this.resolvedName = reading.resolvedName();
        this.condition = rule.getCondition();
        this.threshold = rule.getThreshold();
        this.actualValue = actualValue;
        this.readingMessageId = reading.messageId();
        this.observedAt = reading.observedAt();
        this.triggeredAt = triggeredAt;
    }

    /**
     * Builds the message for the notifier. Channel and target come from the rule, because the
     * notifier owns no rule data (the message must be self-contained, architecture.md §6.2).
     */
    public AlertTriggeredMessage toMessage(RuleReplica rule) {
        return new AlertTriggeredMessage(
                alertId, ruleId, userId, cityKey, resolvedName,
                condition, threshold, actualValue,
                rule.getChannel(), rule.getChannelTarget(),
                observedAt, triggeredAt);
    }

    public UUID getAlertId() {
        return alertId;
    }

    public UUID getRuleId() {
        return ruleId;
    }

    public String getUserId() {
        return userId;
    }

    public String getCityKey() {
        return cityKey;
    }

    public String getResolvedName() {
        return resolvedName;
    }

    public Condition getCondition() {
        return condition;
    }

    public double getThreshold() {
        return threshold;
    }

    public double getActualValue() {
        return actualValue;
    }

    public UUID getReadingMessageId() {
        return readingMessageId;
    }

    public Instant getObservedAt() {
        return observedAt;
    }

    public Instant getTriggeredAt() {
        return triggeredAt;
    }
}
