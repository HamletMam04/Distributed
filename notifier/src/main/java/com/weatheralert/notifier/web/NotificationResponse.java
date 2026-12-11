package com.weatheralert.notifier.web;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.notifier.persistence.Notification;
import com.weatheralert.notifier.persistence.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

/** JSON shape of one notification in {@code GET /api/notifications}. */
public record NotificationResponse(
        UUID id,
        UUID alertId,
        String userId,
        ChannelType channel,
        String target,
        String subject,
        String body,
        NotificationStatus status,
        int attempts,
        String lastError,
        Instant createdAt,
        Instant sentAt) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getAlertId(), n.getUserId(), n.getChannel(), n.getTarget(),
                n.getSubject(), n.getBody(), n.getStatus(), n.getAttempts(), n.getLastError(),
                n.getCreatedAt(), n.getSentAt());
    }
}
