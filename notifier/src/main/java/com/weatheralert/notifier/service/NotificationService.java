package com.weatheralert.notifier.service;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.notifier.channel.NotificationChannel;
import com.weatheralert.notifier.channel.NotificationChannelFactory;
import com.weatheralert.notifier.channel.NotificationContent;
import com.weatheralert.notifier.persistence.Notification;
import com.weatheralert.notifier.persistence.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;

/**
 * Delivers one alert and records the outcome (UC-07).
 *
 * <pre>
 *   row = existing row for this alertId (earlier failed attempt) or a new one
 *   attempts++ → channel.send → SENT, save
 *   on any exception: FAILED + error, save, RETHROW (→ Spring AMQP retries, finally DLQ)
 * </pre>
 *
 * <p><b>Deliberately NOT {@code @Transactional}.</b> With one transaction around everything, the FAILED
 * row would be rolled back together with the exception, and the attempt history would be lost. Here each
 * {@code save} commits on its own. It also means no database connection is held while waiting for a slow
 * webhook or SMTP server.
 *
 * <p><b>Guarantee: at-least-once delivery.</b> If the process dies AFTER {@code send} but BEFORE the SENT
 * row is saved, the alert is redelivered and sent again. No local trick can close that gap with an external
 * receiver (it would need a distributed transaction with the webhook or SMTP server). In every other case
 * the alertId check makes it exactly once. Webhook receivers can de-duplicate by {@code alert.alertId}.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationChannelFactory factory;
    private final NotificationMessageFormatter formatter;
    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationChannelFactory factory, NotificationMessageFormatter formatter,
                               NotificationRepository repository, Clock clock) {
        this.factory = factory;
        this.formatter = formatter;
        this.repository = repository;
        this.clock = clock;
    }

    public Notification deliver(AlertTriggeredMessage alert) {
        Notification notification = repository.findByAlertId(alert.alertId())
                .orElseGet(() -> Notification.forAlert(alert, clock.instant()));
        NotificationContent content = formatter.format(alert);
        notification.startAttempt(content.subject(), content.body());
        try {
            NotificationChannel channel = factory.create(alert.channel(), alert.channelTarget());
            channel.send(content);
            notification.markSent(clock.instant());
            log.info("Alert {} delivered via {} (attempt {})", alert.alertId(), alert.channel(), notification.getAttempts());
            return repository.save(notification);
        } catch (RuntimeException e) {
            notification.markFailed(e.getMessage());
            repository.save(notification);
            log.warn("Alert {} via {} failed (attempt {}): {}", alert.alertId(), alert.channel(),
                    notification.getAttempts(), e.getMessage());
            throw e;
        }
    }
}
