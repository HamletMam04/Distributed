package com.weatheralert.subscription.web;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.subscription.domain.AlertRule;

import java.time.Instant;
import java.util.UUID;

/**
 * JSON returned to clients. A separate record instead of returning the entity directly:
 * <ul>
 *   <li>the API shape does not change when the database schema changes (e.g. cityKey is internal)</li>
 *   <li>no risk of Jackson touching lazy JPA associations outside a transaction</li>
 * </ul>
 */
public record RuleResponse(
        UUID id,
        String userId,
        String city,
        Condition condition,
        double threshold,
        ChannelType channel,
        String channelTarget,
        boolean active,
        long version,
        Instant createdAt,
        Instant updatedAt) {

    public static RuleResponse from(AlertRule rule) {
        return new RuleResponse(rule.getId(), rule.getUserId(), rule.getCity(), rule.getCondition(),
                rule.getThreshold(), rule.getChannel(), rule.getChannelTarget(), rule.isActive(),
                rule.getVersion(), rule.getCreatedAt(), rule.getUpdatedAt());
    }
}
