package com.weatheralert.notifier.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weatheralert.common.messaging.MessagingNames;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Consumer side of {@code weather.alerts} (architecture.md §6.1). Same rules and shape as alert-evaluator's
 * RabbitTopologyConfig: the consumer declares exchange, queue, binding, dead-letter exchange and DLQ.
 *
 * <pre>
 *   weather.alerts --(alert.#)--> notifier.alerts --(rejected)--> weather.dlx --(notifier.alerts)--> notifier.alerts.dlq
 * </pre>
 *
 * <p>(The few lines shared with alert-evaluator are not moved to {@code common}: that would make common
 * depend on Spring AMQP, and common deliberately has only slf4j.)
 */
@Configuration
public class RabbitTopologyConfig {

    @Bean
    public Declarables alertsTopology() {
        TopicExchange alerts = ExchangeBuilder.topicExchange(MessagingNames.ALERTS_EXCHANGE).durable(true).build();
        DirectExchange dlx = ExchangeBuilder.directExchange(MessagingNames.DEAD_LETTER_EXCHANGE).durable(true).build();
        String queueName = MessagingNames.NOTIFIER_ALERTS_QUEUE;
        Queue queue = QueueBuilder.durable(queueName)
                .deadLetterExchange(MessagingNames.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(queueName)
                .build();
        Queue dlq = QueueBuilder.durable(MessagingNames.dlq(queueName)).build();
        return new Declarables(
                alerts, dlx, queue, dlq,
                BindingBuilder.bind(queue).to(alerts).with(MessagingNames.ALL_ALERTS),
                BindingBuilder.bind(dlq).to(dlx).with(queueName));
    }

    /** JSON → record by the listener's parameter type, never by the sender's {@code __TypeId__} header. */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter(objectMapper);
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }

    /** After the last failed retry: reject without requeue → DLQ. */
    @Bean
    public MessageRecoverer messageRecoverer() {
        return new RejectAndDontRequeueRecoverer();
    }
}
