package com.weatheralert.subscription.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weatheralert.common.messaging.MessagingNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.amqp.RabbitTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ setup for the PRODUCER side of {@code subscription.rules}.
 *
 * <p>Rule from architecture.md §6.1: a producer declares only its exchange. Queues and bindings belong
 * to the consumers (alert-evaluator), because only they know what they want to receive.
 *
 * <p>Spring Boot auto-configures the ConnectionFactory, RabbitTemplate and RabbitAdmin. RabbitAdmin
 * declares every Exchange/Queue/Binding bean on the broker when the first connection opens.
 * Declaring is idempotent: re-declaring an existing exchange with the same settings is a no-op.
 */
@Configuration
public class RabbitConfig {

    private static final Logger log = LoggerFactory.getLogger(RabbitConfig.class);

    /** Durable topic exchange: survives a broker restart, and routes by pattern (rule.created, rule.*, ...). */
    @Bean
    public TopicExchange rulesExchange() {
        return ExchangeBuilder.topicExchange(MessagingNames.RULES_EXCHANGE).durable(true).build();
    }

    /**
     * Messages are JSON, written with Spring Boot's own ObjectMapper. That mapper writes Instants as
     * ISO-8601 strings ("2026-07-14T12:00:00Z") and ignores unknown fields, which is the contract in
     * architecture.md §6.2. Boot automatically plugs a MessageConverter bean into the RabbitTemplate.
     */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    /**
     * Makes broker problems visible instead of silent (architecture.md §6.4). Enabled in application.yml by
     * {@code publisher-confirm-type: correlated}, {@code publisher-returns: true}, {@code template.mandatory: true}.
     * <ul>
     *   <li>Confirm callback: the broker tells us whether it accepted each message (ack) or not (nack).</li>
     *   <li>Returns callback: the broker accepted the message but no queue was bound to receive it.
     *       Expected while alert-evaluator has never run, because its queue does not exist yet.</li>
     * </ul>
     */
    @Bean
    public RabbitTemplateCustomizer publisherFeedback() {
        return template -> {
            template.setConfirmCallback((correlationData, ack, cause) -> {
                if (!ack) {
                    log.error("Broker did NOT accept a message: {}", cause);
                }
            });
            template.setReturnsCallback(returned -> log.warn(
                    "Message to exchange '{}' with key '{}' was not routed to any queue: {}",
                    returned.getExchange(), returned.getRoutingKey(), returned.getReplyText()));
        };
    }
}
