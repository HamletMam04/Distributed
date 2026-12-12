package com.weatheralert.subscription;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole service, wired for real: HTTP → controller → service → Postgres → (after commit) RabbitMQ.
 *
 * <p>A test-only queue plays the role of alert-evaluator: it binds to {@code subscription.rules} with
 * {@code rule.*} and we read what arrives. This proves the event is published AFTER the commit, with
 * the right routing key, version, JSON body and correlation header.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class SubscriptionApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4-management");

    /** Nested @TestConfiguration: picked up automatically by @SpringBootTest, adds beans for this test only. */
    @TestConfiguration
    static class TestConsumerQueue {
        /**
         * Exclusive, but NOT auto-delete. ({@code AnonymousQueue} is auto-delete: RabbitMQ deletes it as soon as
         * its last consumer leaves, and every {@code rabbitTemplate.receive(queue, timeout)} is a consumer that
         * leaves. The first receive deleted the queue, so later tests found "no queue", 404.)
         * Exclusive = belongs to this test's connection; RabbitMQ deletes it when that connection closes.
         */
        @Bean
        Queue testRulesQueue() {
            return new Queue("test.rules." + UUID.randomUUID(), false, true, false); // durable, exclusive, autoDelete
        }

        @Bean
        Binding testRulesBinding(Queue testRulesQueue, TopicExchange rulesExchange) {
            return BindingBuilder.bind(testRulesQueue).to(rulesExchange).with(MessagingNames.ALL_RULE_EVENTS);
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private Queue testRulesQueue;
    @Autowired
    private ObjectMapper objectMapper;

    private Message nextMessage() {
        Message message = rabbitTemplate.receive(testRulesQueue.getName(), 5_000);
        assertThat(message).as("a rule event within 5 s").isNotNull();
        return message;
    }

    private RuleChangedEvent body(Message message) throws Exception {
        return objectMapper.readValue(message.getBody(), RuleChangedEvent.class);
    }

    @Test
    void ruleLifecyclePublishesCreatedUpdatedDeletedWithIncreasingVersions() throws Exception {
        // --- create ---
        String created = mvc.perform(post("/api/rules")
                        .header(MessageHeaders.HTTP_CORRELATION_ID, "it-create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"alice","city":" Berlin ","condition":"TEMPERATURE_ABOVE",
                                 "threshold":30,"channel":"CONSOLE"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode createdJson = objectMapper.readTree(created);
        String id = createdJson.get("id").asText();

        Message createdMessage = nextMessage();
        assertThat(createdMessage.getMessageProperties().getReceivedRoutingKey()).isEqualTo("rule.created");
        assertThat((String) createdMessage.getMessageProperties().getHeader(MessageHeaders.AMQP_CORRELATION_ID))
                .isEqualTo("it-create");
        RuleChangedEvent createdEvent = body(createdMessage);
        assertThat(createdEvent.type()).isEqualTo(RuleChangeType.CREATED);
        assertThat(createdEvent.ruleId().toString()).isEqualTo(id);
        assertThat(createdEvent.cityKey()).isEqualTo("berlin");
        assertThat(createdEvent.version()).isZero();

        // --- the poller's internal endpoint now lists the city ---
        mvc.perform(get("/internal/cities"))
                .andExpect(status().isOk())
                .andExpect(content().json("[\"berlin\"]"));

        // --- update ---
        mvc.perform(put("/api/rules/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"city":"Berlin","condition":"TEMPERATURE_ABOVE","threshold":35,"channel":"CONSOLE"}
                                """))
                .andExpect(status().isOk());
        RuleChangedEvent updatedEvent = body(nextMessage());
        assertThat(updatedEvent.type()).isEqualTo(RuleChangeType.UPDATED);
        assertThat(updatedEvent.threshold()).isEqualTo(35);
        assertThat(updatedEvent.version()).isEqualTo(1);

        // --- delete ---
        mvc.perform(delete("/api/rules/{id}", id)).andExpect(status().isNoContent());
        RuleChangedEvent deletedEvent = body(nextMessage());
        assertThat(deletedEvent.type()).isEqualTo(RuleChangeType.DELETED);
        assertThat(deletedEvent.version()).isEqualTo(2);

        mvc.perform(get("/api/rules/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void rejectedRequestPublishesNothing() throws Exception {
        mvc.perform(post("/api/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"alice","city":"Berlin","condition":"TEMPERATURE_ABOVE",
                                 "threshold":30,"channel":"EMAIL","channelTarget":"nope"}
                                """))
                .andExpect(status().isBadRequest());

        assertThat(rabbitTemplate.receive(testRulesQueue.getName(), 1_000)).isNull();
    }
}
