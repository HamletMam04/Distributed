package com.weatheralert.evaluator.messaging;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * PUBLISH/SUBSCRIBE, publisher side: sends {@link AlertTriggeredMessage}s to {@code weather.alerts}
 * with routing key {@code alert.<channel>.<condition>}.
 *
 * <p><b>Different from subscription-api's publisher, on purpose.</b> It is called INSIDE the evaluation
 * transaction, before the commit, and it WAITS for the broker's confirm. If the broker does not confirm,
 * it throws, so the transaction rolls back and the reading is retried. Compare the two failure modes:
 * <ul>
 *   <li>Publish after commit (subscription-api style): commit OK, publish fails → the rule is stored as
 *       "triggered" but no alert left. The user is never told. <b>Lost alert.</b></li>
 *   <li>Publish before commit (here): publish OK, commit fails → the retry publishes again. Because the
 *       alert id is deterministic, it is the SAME id, and the idempotent notifier sends it only once.
 *       <b>Harmless duplicate.</b></li>
 * </ul>
 * We prefer the duplicate. The price: a reading's processing waits up to {@link #DEFAULT_CONFIRM_TIMEOUT}
 * per alert for the broker's confirm (normally a few milliseconds).
 */
@Component
public class AlertPublisher {

    static final Duration DEFAULT_CONFIRM_TIMEOUT = Duration.ofSeconds(5);

    private static final Logger log = LoggerFactory.getLogger(AlertPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final Duration confirmTimeout;

    @Autowired
    public AlertPublisher(RabbitTemplate rabbitTemplate) {
        this(rabbitTemplate, DEFAULT_CONFIRM_TIMEOUT);
    }

    /** For unit tests, which use a short timeout. {@code @Autowired} above tells Spring which constructor to use. */
    AlertPublisher(RabbitTemplate rabbitTemplate, Duration confirmTimeout) {
        this.rabbitTemplate = rabbitTemplate;
        this.confirmTimeout = confirmTimeout;
    }

    public void publish(AlertTriggeredMessage alert) {
        // Set by AbstractMessageConsumer for the reading being processed: the trace continues to the notifier.
        String correlationId = MDC.get(MessageHeaders.MDC_CORRELATION_ID);
        // CorrelationData links the broker's confirm to THIS message. Its id appears in broker-side logs.
        CorrelationData confirmData = new CorrelationData(alert.alertId().toString());
        try {
            rabbitTemplate.convertAndSend(
                    MessagingNames.ALERTS_EXCHANGE,
                    alert.routingKey(),
                    alert,
                    message -> {
                        if (correlationId != null) {
                            message.getMessageProperties().setHeader(MessageHeaders.AMQP_CORRELATION_ID, correlationId);
                        }
                        return message;
                    },
                    confirmData);

            // getFuture() completes when the broker answers ack/nack (requires publisher-confirm-type: correlated).
            CorrelationData.Confirm confirm = confirmData.getFuture().get(confirmTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!confirm.isAck()) {
                throw new AlertPublishException("Broker rejected alert " + alert.alertId() + ": " + confirm.getReason());
            }
            log.info("Published alert {} for rule {} ({} {} {}, actual {})", alert.alertId(), alert.ruleId(),
                    alert.condition(), alert.threshold(), alert.condition().unit(), alert.actualValue());
        } catch (AmqpException | ExecutionException e) {
            throw new AlertPublishException("Could not publish alert " + alert.alertId(), e);
        } catch (TimeoutException e) {
            throw new AlertPublishException("No broker confirm for alert " + alert.alertId() + " within " + confirmTimeout, e);
        } catch (InterruptedException e) {
            // Restore the flag so the container can see that the thread was asked to stop (e.g. shutdown).
            Thread.currentThread().interrupt();
            throw new AlertPublishException("Interrupted while waiting for the confirm of alert " + alert.alertId(), e);
        }
    }
}
