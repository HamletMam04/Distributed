package com.weatheralert.evaluator.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weatheralert.common.messaging.MessagingNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import org.springframework.boot.autoconfigure.amqp.RabbitTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ objects of alert-evaluator (architecture.md §6.1).
 *
 * <p>Rule: the CONSUMER declares exchange + queue + binding + dead-letter queue, because only it knows
 * what it wants to receive. The PRODUCER declares only its exchange. This service is both:
 * <ul>
 *   <li>consumer of {@code subscription.rules} and {@code weather.readings} → declares both exchanges,
 *       its two queues, their bindings and DLQs;</li>
 *   <li>producer on {@code weather.alerts} → declares that exchange only.</li>
 * </ul>
 *
 * <p>Spring Boot's RabbitAdmin declares every {@link Declarables} bean when the first connection opens.
 * Declaring is idempotent: the same exchange declared by subscription-api and by this service is fine,
 * as long as the settings (type, durable) are identical, which they are, because both use
 * {@link MessagingNames} and the same builder calls.
 */
@Configuration
public class RabbitTopologyConfig {

    private static final Logger log = LoggerFactory.getLogger(RabbitTopologyConfig.class);

    /**
     * The dead-letter exchange and nothing else. "direct": routes by exact key. Each queue dead-letters
     * with its own name as the key, so its DLQ is bound with that same name.
     */
    @Bean
    public Declarables deadLetterExchange() {
        // The typed variable is REQUIRED. ExchangeBuilder.build() is generic ("returns whatever type you need").
        // Passed directly as the only argument, the compiler picks the constructor Declarables(Collection<?>)
        // over Declarables(Declarable...), infers "build() returns a Collection", and the start-up fails with
        // ClassCastException: DirectExchange cannot be cast to Collection. (Found by AlertEvaluatorIT.)
        DirectExchange dlx = ExchangeBuilder.directExchange(MessagingNames.DEAD_LETTER_EXCHANGE).durable(true).build();
        return new Declarables(dlx);
    }

    /** subscription.rules → alert-evaluator.rules (binding {@code rule.*}) + its DLQ. */
    @Bean
    public Declarables rulesTopology() {
        TopicExchange exchange = ExchangeBuilder.topicExchange(MessagingNames.RULES_EXCHANGE).durable(true).build();
        return consumerQueue(exchange, MessagingNames.EVALUATOR_RULES_QUEUE, MessagingNames.ALL_RULE_EVENTS);
    }

    /** weather.readings → alert-evaluator.readings (binding {@code reading.#}) + its DLQ. */
    @Bean
    public Declarables readingsTopology() {
        TopicExchange exchange = ExchangeBuilder.topicExchange(MessagingNames.READINGS_EXCHANGE).durable(true).build();
        return consumerQueue(exchange, MessagingNames.EVALUATOR_READINGS_QUEUE, MessagingNames.ALL_READINGS);
    }

    /** weather.alerts: we only publish here. The notifier declares its own queue on it. */
    @Bean
    public TopicExchange alertsExchange() {
        return ExchangeBuilder.topicExchange(MessagingNames.ALERTS_EXCHANGE).durable(true).build();
    }

    /**
     * One consumer queue, wired for dead-lettering:
     * <pre>
     *   exchange --(bindingKey)--> queue --(rejected: x-dead-letter-*)--> weather.dlx --(queue name)--> queue.dlq
     * </pre>
     * The two {@code x-dead-letter-*} queue arguments tell RabbitMQ where to move a rejected message.
     * Queue arguments cannot be changed after a queue exists: changing them later means deleting the queue.
     */
    private static Declarables consumerQueue(TopicExchange exchange, String queueName, String bindingKey) {
        Queue queue = QueueBuilder.durable(queueName)
                .deadLetterExchange(MessagingNames.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(queueName)
                .build();
        Queue dlq = QueueBuilder.durable(MessagingNames.dlq(queueName)).build();
        DirectExchange dlx = ExchangeBuilder.directExchange(MessagingNames.DEAD_LETTER_EXCHANGE).durable(true).build();
        return new Declarables(
                exchange,
                queue,
                BindingBuilder.bind(queue).to(exchange).with(bindingKey),
                dlq,
                BindingBuilder.bind(dlq).to(dlx).with(queueName));
    }

    /**
     * JSON ⇄ records with Spring Boot's ObjectMapper (ISO-8601 dates, unknown fields ignored, §6.2).
     *
     * <p>{@code setAlwaysConvertToInferredType(true)}: the target class is the {@code @RabbitListener}
     * method's parameter type, never the {@code __TypeId__} header the producer adds. So the consumer does
     * not trust a class name chosen by the sender, and producer and consumer may name their classes differently.
     */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter(objectMapper);
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }

    /**
     * What happens after the last failed retry (architecture.md §6.5): reject WITHOUT requeue, so RabbitMQ
     * moves the message to the DLQ. Spring Boot would choose this recoverer by default as well. Declaring it
     * makes the choice visible.
     */
    @Bean
    public MessageRecoverer messageRecoverer() {
        return new RejectAndDontRequeueRecoverer();
    }

    /**
     * Logs alerts that reached the exchange but no queue (notifier never started, so its queue does not
     * exist). Whether the broker ACCEPTED a message at all is checked by AlertPublisher itself.
     */
    @Bean
    public RabbitTemplateCustomizer returnsLogger() {
        return template -> template.setReturnsCallback(returned -> log.error(
                "Alert to exchange '{}' with key '{}' was not routed to any queue ({}). Is the notifier running?",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyText()));
    }
}
