package com.weatheralert.common.message;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the JSON "wire format" of the message records.
 *
 * <p>The ObjectMapper is configured like Spring Boot's: dates as ISO-8601 strings, unknown properties
 * ignored. The services will use Spring Boot's mapper for RabbitMQ, so this is what goes on the wire.
 */
class MessageContractTest {

    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final AlertTriggeredMessage alert = new AlertTriggeredMessage(
            UUID.randomUUID(), UUID.randomUUID(), "alice", "berlin", "Berlin",
            Condition.TEMPERATURE_ABOVE, 30.0, 32.4,
            ChannelType.WEBHOOK, "https://example.org/hook",
            Instant.parse("2026-07-14T13:00:00Z"), Instant.parse("2026-07-14T13:04:13Z"));

    @Test
    void alertRoundTripsThroughJson() throws Exception {
        String json = mapper.writeValueAsString(alert);

        assertThat(mapper.readValue(json, AlertTriggeredMessage.class)).isEqualTo(alert);
    }

    @Test
    void jsonUsesDocumentedFieldNamesAndIsoTimestamps() throws Exception {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(alert));

        assertThat(json.get("condition").asText()).isEqualTo("TEMPERATURE_ABOVE");
        assertThat(json.get("observedAt").asText()).isEqualTo("2026-07-14T13:00:00Z");
        // routingKey() is a helper method, not part of the payload
        assertThat(json.has("routingKey")).isFalse();
    }

    @Test
    void olderConsumerIgnoresFieldsAddedByNewerProducer() throws Exception {
        String jsonWithExtraField = """
                {"eventId":"%s","type":"DELETED","ruleId":"%s","version":4,
                 "occurredAt":"2026-07-14T12:00:00Z","someFutureField":"x"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        RuleChangedEvent event = mapper.readValue(jsonWithExtraField, RuleChangedEvent.class);

        assertThat(event.type()).isEqualTo(RuleChangeType.DELETED);
        assertThat(event.version()).isEqualTo(4);
    }

    @Test
    void routingKeysFollowNamingConvention() {
        assertThat(alert.routingKey()).isEqualTo("alert.webhook.temperature_above");
        assertThat(RuleChangeType.UPDATED.routingKey()).isEqualTo("rule.updated");
    }
}
