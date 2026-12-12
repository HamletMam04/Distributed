package com.weatheralert.evaluator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import com.weatheralert.evaluator.persistence.RuleReplicaRepository;
import com.weatheralert.evaluator.service.AlertIdGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static com.weatheralert.evaluator.TestData.event;
import static com.weatheralert.evaluator.TestData.reading;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole service against a real PostgreSQL and a real RabbitMQ (Testcontainers).
 *
 * <p>The test plays the other services: it publishes rule events (like subscription-api) and readings
 * (like weather-poller) to their exchanges, and reads alerts from a test queue bound to
 * {@code weather.alerts} (like the notifier). Skipped when no Docker is available.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AlertEvaluatorIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4-management");

    @TestConfiguration
    static class TestNotifierQueue {
        /**
         * Exclusive, but NOT auto-delete. ({@code AnonymousQueue} is auto-delete: RabbitMQ deletes it as soon as
         * its last consumer leaves, and every {@code rabbitTemplate.receive(queue, timeout)} is a consumer that
         * leaves. The first receive deleted the queue, so later tests found "no queue", 404.)
         * Exclusive = belongs to this test's connection; RabbitMQ deletes it when that connection closes.
         */
        @Bean
        Queue testAlertsQueue() {
            return new Queue("test.alerts." + UUID.randomUUID(), false, true, false); // durable, exclusive, autoDelete
        }

        @Bean
        Binding testAlertsBinding(Queue testAlertsQueue, TopicExchange alertsExchange) {
            return BindingBuilder.bind(testAlertsQueue).to(alertsExchange).with(MessagingNames.ALL_ALERTS);
        }
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private Queue testAlertsQueue;
    @Autowired
    private RuleReplicaRepository replicas;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MockMvc mvc;

    private final AlertIdGenerator ids = new AlertIdGenerator();

    private void publishRuleEvent(RuleChangedEvent event) {
        rabbitTemplate.convertAndSend(MessagingNames.RULES_EXCHANGE, event.type().routingKey(), event);
    }

    private void publishReading(WeatherReadingMessage reading, String correlationId) {
        rabbitTemplate.convertAndSend(MessagingNames.READINGS_EXCHANGE, MessagingNames.readingKey(reading.cityKey()),
                reading, m -> {
                    m.getMessageProperties().setHeader(MessageHeaders.AMQP_CORRELATION_ID, correlationId);
                    return m;
                });
    }

    @Test
    void hotReadingFiresExactlyOneAlertAndARepeatedReadingFiresNone() throws Exception {
        UUID ruleId = UUID.randomUUID();
        publishRuleEvent(event(RuleChangeType.CREATED, ruleId, 0, "hamburg", Condition.TEMPERATURE_ABOVE, 30, true));
        // Consumers run on other threads: wait until the replica is visible in the database.
        await().atMost(Duration.ofSeconds(10)).until(() -> replicas.findById(ruleId).isPresent());

        WeatherReadingMessage hot = reading(UUID.randomUUID(), "hamburg", 32.4);
        publishReading(hot, "it-reading-1");

        Message alertMessage = rabbitTemplate.receive(testAlertsQueue.getName(), 10_000);
        assertThat(alertMessage).as("an alert within 10 s").isNotNull();
        assertThat(alertMessage.getMessageProperties().getReceivedRoutingKey()).isEqualTo("alert.console.temperature_above");
        assertThat((String) alertMessage.getMessageProperties().getHeader(MessageHeaders.AMQP_CORRELATION_ID))
                .isEqualTo("it-reading-1");
        AlertTriggeredMessage alert = objectMapper.readValue(alertMessage.getBody(), AlertTriggeredMessage.class);
        assertThat(alert.alertId()).isEqualTo(ids.alertId(ruleId, hot.messageId()));
        assertThat(alert.actualValue()).isEqualTo(32.4);

        await().atMost(Duration.ofSeconds(5)).until(() -> replicas.findById(ruleId).orElseThrow().isCurrentlyTriggered());

        // Same reading again (a redelivery) and a second hot reading: the rule is already triggered → nothing.
        publishReading(hot, "it-reading-2");
        publishReading(reading(UUID.randomUUID(), "hamburg", 33.0), "it-reading-3");
        assertThat(rabbitTemplate.receive(testAlertsQueue.getName(), 2_000)).isNull();

        mvc.perform(get("/api/alerts").param("userId", "alice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.alertId == '%s')]", alert.alertId()).exists());
    }

    @Test
    void lateStaleEventCannotResurrectADeletedRule() {
        UUID ruleId = UUID.randomUUID();
        publishRuleEvent(event(RuleChangeType.CREATED, ruleId, 0, "munich", Condition.TEMPERATURE_ABOVE, 30, true));
        publishRuleEvent(event(RuleChangeType.DELETED, ruleId, 2, "munich", Condition.TEMPERATURE_ABOVE, 30, true));
        await().atMost(Duration.ofSeconds(10)).until(() -> replicas.findById(ruleId)
                .map(r -> r.isDeleted()).orElse(false));

        // UPDATED v1 was delayed and arrives after the delete.
        publishRuleEvent(event(RuleChangeType.UPDATED, ruleId, 1, "munich", Condition.TEMPERATURE_ABOVE, 25, true));
        publishReading(reading(UUID.randomUUID(), "munich", 40.0), "it-stale");

        assertThat(rabbitTemplate.receive(testAlertsQueue.getName(), 3_000)).isNull();
        assertThat(replicas.findById(ruleId).orElseThrow().isActive()).isFalse();
    }

    @Test
    void unreadableMessageIsRetriedThenDeadLettered() {
        // Not valid JSON for a WeatherReadingMessage: conversion fails on every attempt.
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        Message poison = new Message("{not json".getBytes(StandardCharsets.UTF_8), properties);
        rabbitTemplate.send(MessagingNames.READINGS_EXCHANGE, "reading.berlin", poison);

        // 3 attempts with 1 s + 2 s back-off, then rejected → weather.dlx → alert-evaluator.readings.dlq.
        Message deadLettered = rabbitTemplate.receive(MessagingNames.dlq(MessagingNames.EVALUATOR_READINGS_QUEUE), 15_000);
        assertThat(deadLettered).as("the message in the DLQ").isNotNull();
        assertThat(new String(deadLettered.getBody(), StandardCharsets.UTF_8)).isEqualTo("{not json");
    }
}
