package com.weatheralert.subscription.messaging;

import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * PUBLISH/SUBSCRIBE pattern, publisher side (design-patterns.md §2.2).
 *
 * <p>Sends each committed rule change to the {@code subscription.rules} exchange. This class does not
 * know who consumes the events (today alert-evaluator, maybe more tomorrow).
 *
 * <p>{@code @TransactionalEventListener(phase = AFTER_COMMIT)}: Spring calls {@link #publish} only
 * after the database transaction of AlertRuleService has committed (see that class's comment).
 */
@Component
public class RuleEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RuleEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public RuleEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(RuleChangedEvent event) {
        // Still on the HTTP request's thread, so the MDC still holds that request's correlation id.
        String correlationId = MDC.get(MessageHeaders.MDC_CORRELATION_ID);
        try {
            rabbitTemplate.convertAndSend(
                    MessagingNames.RULES_EXCHANGE,
                    event.type().routingKey(),          // rule.created | rule.updated | rule.deleted
                    event,                              // → JSON via Jackson2JsonMessageConverter
                    message -> {                        // MessagePostProcessor: adjust the AMQP message before sending
                        if (correlationId != null) {
                            message.getMessageProperties().setHeader(MessageHeaders.AMQP_CORRELATION_ID, correlationId);
                        }
                        return message;
                    });
            log.info("Published {} for rule {} (version {})", event.type(), event.ruleId(), event.version());
        } catch (AmqpException e) {
            // The rule IS saved (the transaction already committed), but the event is lost.
            // This is the known "dual write" limitation (architecture.md §13.1; fix = transactional outbox).
            // We log it loudly but do not fail the HTTP request, because the user's change did succeed.
            log.error("Rule {} was saved but its {} event could NOT be published", event.ruleId(), event.type(), e);
        }
    }
}
