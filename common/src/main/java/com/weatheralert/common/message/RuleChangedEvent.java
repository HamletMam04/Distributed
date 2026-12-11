package com.weatheralert.common.message;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by subscription-api on exchange {@code subscription.rules} after a rule change is committed.
 *
 * <p>It carries the WHOLE rule ("event-carried state transfer"), so alert-evaluator can keep its
 * own copy without calling subscription-api back.
 *
 * <p>{@code version} lets the consumer ignore duplicates and out-of-order events: an event is only
 * applied if its version is greater than the version the consumer already has. For DELETED the
 * version is the rule's last version + 1, so a delete is always "newer" than the last update.
 *
 * <p>A Java {@code record}: immutable, with constructor, accessors, equals/hashCode/toString generated.
 * Jackson (2.12+) serialises records without any annotations.
 */
public record RuleChangedEvent(
        UUID eventId,
        RuleChangeType type,
        UUID ruleId,
        long version,
        String userId,
        String cityKey,
        Condition condition,
        double threshold,
        ChannelType channel,
        String channelTarget,
        boolean active,
        Instant occurredAt) {
}
