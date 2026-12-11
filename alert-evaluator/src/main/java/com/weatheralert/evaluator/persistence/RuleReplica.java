package com.weatheralert.evaluator.persistence;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * alert-evaluator's local copy of one rule (EVENT-CARRIED STATE TRANSFER, architecture.md §4.3, ADR-03).
 *
 * <p>subscription-api owns rules. This service never calls it: every {@link RuleChangedEvent} carries the
 * whole rule, and {@link #applyEvent} copies it here. So the evaluator keeps working while
 * subscription-api is down.
 *
 * <p>Two fields exist only here:
 * <ul>
 *   <li>{@code sourceVersion}: version of the last applied event. Used to ignore duplicates and
 *       out-of-order events.</li>
 *   <li>{@code currentlyTriggered}: edge-trigger state (ADR-05). {@code true} after an alert fired, until the
 *       condition is no longer met.</li>
 * </ul>
 *
 * <p><b>Deleted rules become tombstones</b> ({@code deleted = true, active = false}) instead of being removed.
 * Why: imagine UPDATED v1 is delayed and arrives after DELETED v2. With the row gone, v1 would look like a
 * brand-new rule and bring the deleted rule back to life. With the tombstone, v1 ≤ 2 is recognised as stale.
 * Cost: one small row per deleted rule.
 *
 * <p>No setters: state changes only through the methods below, which keep the rules above in one place.
 */
@Entity
@Table(name = "rule_replica")
public class RuleReplica {

    /** subscription-api's id, copied from the event. Not generated here. */
    @Id
    @Column(name = "rule_id")
    private UUID ruleId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "city_key", nullable = false)
    private String cityKey;

    /** Stored as the enum NAME ("TEMPERATURE_ABOVE"), never as its position, which would break if the order changed. */
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_type", nullable = false)
    private Condition condition;

    @Column(nullable = false)
    private double threshold;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChannelType channel;

    @Column(name = "channel_target")
    private String channelTarget;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false)
    private boolean deleted;

    /**
     * NOT a JPA {@code @Version}: that would be OUR optimistic-locking counter, incremented by Hibernate.
     * This is subscription-api's version, copied from the event.
     */
    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    @Column(name = "currently_triggered", nullable = false)
    private boolean currentlyTriggered;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Required by JPA (Hibernate creates instances by reflection). {@code protected}: not for our code. */
    protected RuleReplica() {
    }

    /** First event ever seen for this rule (normally CREATED, but any type works: see class comment). */
    public static RuleReplica fromEvent(RuleChangedEvent event, Instant now) {
        RuleReplica replica = new RuleReplica();
        replica.ruleId = event.ruleId();
        replica.copyFields(event, now);
        return replica;
    }

    /**
     * Applies a NEWER event. The caller ({@code RuleReplicaService}) has already checked the version.
     *
     * <p>The trigger state is reset when the rule effectively became a different rule, or was switched
     * back on. Example: the rule "Berlin above 30 °C" has fired. The user changes it to "above 35 °C".
     * Without a reset, it would stay "triggered" and never fire for 35 °C until the temperature first
     * dropped below 30. Changing only the channel (e.g. CONSOLE → EMAIL) does NOT reset it: the user
     * already got this alert.
     */
    public void applyEvent(RuleChangedEvent event, Instant now) {
        boolean ruleChanged = !Objects.equals(cityKey, event.cityKey())
                || condition != event.condition()
                || Double.compare(threshold, event.threshold()) != 0;
        boolean reactivated = !active && event.active() && event.type() != RuleChangeType.DELETED;
        copyFields(event, now);
        if (ruleChanged || reactivated) {
            currentlyTriggered = false;
        }
    }

    private void copyFields(RuleChangedEvent event, Instant now) {
        this.userId = event.userId();
        this.cityKey = event.cityKey();
        this.condition = event.condition();
        this.threshold = event.threshold();
        this.channel = event.channel();
        this.channelTarget = event.channelTarget();
        this.deleted = event.type() == RuleChangeType.DELETED;
        // A tombstone is never active, whatever the event says (the DELETED event carries the old flag).
        this.active = event.active() && !deleted;
        this.sourceVersion = event.version();
        this.updatedAt = now;
    }

    /** True if {@code version} is not newer than what we already have: a duplicate or an out-of-order event. */
    public boolean isStale(long version) {
        return version <= sourceVersion;
    }

    /** The condition became true and an alert fired. */
    public void markTriggered() {
        this.currentlyTriggered = true;
    }

    /** The condition is false again: the next time it becomes true, fire again. */
    public void rearm() {
        this.currentlyTriggered = false;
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

    public Condition getCondition() {
        return condition;
    }

    public double getThreshold() {
        return threshold;
    }

    public ChannelType getChannel() {
        return channel;
    }

    public String getChannelTarget() {
        return channelTarget;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public long getSourceVersion() {
        return sourceVersion;
    }

    public boolean isCurrentlyTriggered() {
        return currentlyTriggered;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
