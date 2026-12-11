package com.weatheralert.poller.messaging;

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
 * Producer side of {@code weather.readings}: declares only the exchange (queues belong to consumers,
 * architecture.md §6.1). Same structure as subscription-api's RabbitConfig.
 */
@Configuration
public class RabbitConfig {

    private static final Logger log = LoggerFactory.getLogger(RabbitConfig.class);

    @Bean
    public TopicExchange readingsExchange() {
        return ExchangeBuilder.topicExchange(MessagingNames.READINGS_EXCHANGE).durable(true).build();
    }

    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    /** Log nacks and unroutable readings (e.g. alert-evaluator never started, so its queue does not exist). */
    @Bean
    public RabbitTemplateCustomizer publisherFeedback() {
        return template -> {
            template.setConfirmCallback((correlationData, ack, cause) -> {
                if (!ack) {
                    log.error("Broker did NOT accept a reading: {}", cause);
                }
            });
            template.setReturnsCallback(returned -> log.warn(
                    "Reading with key '{}' was not routed to any queue: {}",
                    returned.getRoutingKey(), returned.getReplyText()));
        };
    }
}
