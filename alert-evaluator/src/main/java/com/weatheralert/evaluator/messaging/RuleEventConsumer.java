package com.weatheralert.evaluator.messaging;

import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.messaging.AbstractMessageConsumer;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import com.weatheralert.evaluator.service.RuleReplicaService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes rule changes from {@code alert-evaluator.rules}. Uses the TEMPLATE METHOD from {@code common}:
 * {@link #onMessage} only hands over to {@code consume(...)}, which runs the fixed steps
 * (correlation id → duplicate check → process → log) and calls back the methods below.
 *
 * <p>{@code concurrency = "1"}: one listener thread, so events are processed in the order the queue holds
 * them. The version check would make even parallel processing correct; one thread just avoids
 * pointless "stale" skips.
 */
@Component
public class RuleEventConsumer extends AbstractMessageConsumer<RuleChangedEvent> {

    private final RuleReplicaService replicas;

    public RuleEventConsumer(RuleReplicaService replicas) {
        this.replicas = replicas;
    }

    /**
     * Spring AMQP calls this for each message: the JSON body becomes a {@link RuleChangedEvent} (inferred from
     * the parameter type) and the {@code x-correlation-id} header, if present, becomes {@code correlationId}.
     * If this method throws, the retry/dead-letter configuration in application.yml applies.
     */
    @RabbitListener(queues = MessagingNames.EVALUATOR_RULES_QUEUE, concurrency = "1")
    public void onMessage(RuleChangedEvent event,
                          @Header(name = MessageHeaders.AMQP_CORRELATION_ID, required = false) String correlationId) {
        consume(event, correlationId);
    }

    @Override
    protected String messageId(RuleChangedEvent event) {
        return event.type() + " v" + event.version() + " of rule " + event.ruleId() + " (event " + event.eventId() + ")";
    }

    /** Idempotent-consumer hook: an event we already have (or something newer) is skipped. */
    @Override
    protected boolean alreadyProcessed(RuleChangedEvent event) {
        return replicas.isStale(event);
    }

    @Override
    protected void process(RuleChangedEvent event) {
        replicas.apply(event);
    }
}
