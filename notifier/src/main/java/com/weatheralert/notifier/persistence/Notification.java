package com.weatheralert.notifier.persistence;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One alert's delivery record: what was sent, where, how often it was tried, and the result.
 *
 * <p><b>{@code alertId} is UNIQUE</b> (database constraint). It is the IDEMPOTENCY KEY: the alert-evaluator
 * may deliver the same alert twice (redelivery, or a retry that re-published it with the same deterministic
 * id). Before sending, AlertConsumer checks "is there a SENT notification with this alertId?" and skips.
 * One row per alert, however many attempts: a failed attempt and the later successful one update the same row.
 *
 * <p>The row is saved only AFTER an attempt, so {@code status} is always SENT or FAILED in the database.
 */
@Entity
@Table(name = "notification")
public class Notification {

    @Id
    private UUID id;

    @Column(name = "alert_id", nullable = false, unique = true)
    private UUID alertId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChannelType channel;

    /** URL or e-mail address; null for CONSOLE. */
    private String target;

    private String subject;

    private String body;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected Notification() {
    }

    /** First attempt for this alert. Not saved yet: {@link #markSent} or {@link #markFailed} comes first. */
    public static Notification forAlert(AlertTriggeredMessage alert, Instant now) {
        Notification n = new Notification();
        n.id = UUID.randomUUID();
        n.alertId = alert.alertId();
        n.userId = alert.userId();
        n.channel = alert.channel();
        n.target = alert.channelTarget();
        n.createdAt = now;
        return n;
    }

    /** Called before every attempt, so {@code attempts} counts tries, including the failed ones. */
    public void startAttempt(String subject, String body) {
        this.subject = subject;
        this.body = body;
        this.attempts++;
    }

    public void markSent(Instant now) {
        this.status = NotificationStatus.SENT;
        this.sentAt = now;
        this.lastError = null;
    }

    /** Keeps the error text short enough for the column (and for humans). */
    public void markFailed(String error) {
        this.status = NotificationStatus.FAILED;
        this.lastError = (error == null || error.length() <= 1000) ? error : error.substring(0, 1000);
    }

    public UUID getId() {
        return id;
    }

    public UUID getAlertId() {
        return alertId;
    }

    public String getUserId() {
        return userId;
    }

    public ChannelType getChannel() {
        return channel;
    }

    public String getTarget() {
        return target;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
