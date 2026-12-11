package com.weatheralert.notifier.messaging;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.messaging.AbstractMessageConsumer;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import com.weatheralert.notifier.persistence.NotificationRepository;
import com.weatheralert.notifier.persistence.NotificationStatus;
import com.weatheralert.notifier.service.NotificationService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes alerts from {@code notifier.alerts}. TEMPLATE METHOD subclass (common) and IDEMPOTENT CONSUMER:
 * {@link #alreadyProcessed} skips an alert whose notification is already SENT. That is what turns the
 * pipeline's at-least-once delivery into "the user is told once" (architecture.md §6.6).
 *
 * <p>Only SENT counts as done. An alert whose last attempt FAILED is delivered again.
 */
@Component
public class AlertConsumer extends AbstractMessageConsumer<AlertTriggeredMessage> {

    private final NotificationService service;
    private final NotificationRepository repository;

    public AlertConsumer(NotificationService service, NotificationRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    @RabbitListener(queues = MessagingNames.NOTIFIER_ALERTS_QUEUE)
    public void onMessage(AlertTriggeredMessage alert,
                          @Header(name = MessageHeaders.AMQP_CORRELATION_ID, required = false) String correlationId) {
        consume(alert, correlationId);
    }

    @Override
    protected String messageId(AlertTriggeredMessage alert) {
        return "alert " + alert.alertId() + " (" + alert.channel() + ", user " + alert.userId() + ")";
    }

    @Override
    protected boolean alreadyProcessed(AlertTriggeredMessage alert) {
        return repository.existsByAlertIdAndStatus(alert.alertId(), NotificationStatus.SENT);
    }

    @Override
    protected void process(AlertTriggeredMessage alert) {
        service.deliver(alert);
    }
}
