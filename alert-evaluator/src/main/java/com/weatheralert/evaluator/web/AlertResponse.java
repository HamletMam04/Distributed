package com.weatheralert.evaluator.web;

import com.weatheralert.common.message.Condition;
import com.weatheralert.evaluator.persistence.TriggeredAlert;

import java.time.Instant;
import java.util.UUID;

/**
 * JSON shape of one alert in {@code GET /api/alerts}. A separate record instead of the entity itself, so
 * the API does not change when a column is added, and Jackson never touches a JPA object.
 */
public record AlertResponse(
        UUID alertId,
        UUID ruleId,
        String userId,
        String cityKey,
        String resolvedName,
        Condition condition,
        double threshold,
        double actualValue,
        String unit,
        Instant observedAt,
        Instant triggeredAt) {

    public static AlertResponse from(TriggeredAlert alert) {
        return new AlertResponse(
                alert.getAlertId(), alert.getRuleId(), alert.getUserId(), alert.getCityKey(), alert.getResolvedName(),
                alert.getCondition(), alert.getThreshold(), alert.getActualValue(), alert.getCondition().unit(),
                alert.getObservedAt(), alert.getTriggeredAt());
    }
}
