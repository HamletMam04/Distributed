package com.weatheralert.evaluator.messaging;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * The publisher must only return normally when the broker ACKed the message. The mocked RabbitTemplate plays
 * the broker: in each test it completes the CorrelationData future with ack, nack, or not at all.
 */
@ExtendWith(MockitoExtension.class)
class AlertPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    private final AlertTriggeredMessage alert = new AlertTriggeredMessage(
            UUID.randomUUID(), UUID.randomUUID(), "alice", "berlin", "Berlin", Condition.TEMPERATURE_ABOVE,
            30.0, 32.4, ChannelType.WEBHOOK, "http://hook.test/x", Instant.EPOCH, Instant.EPOCH);

    private AlertPublisher publisher() {
        return new AlertPublisher(rabbitTemplate, Duration.ofMillis(200));
    }

    /** Makes the mocked convertAndSend answer like a broker: complete the confirm future with ack/nack. */
    private void brokerAnswers(boolean ack) {
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(4);
            data.getFuture().complete(new CorrelationData.Confirm(ack, ack ? null : "queue full"));
            return null;
        }).when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void ackedAlertIsSentToTheAlertsExchangeWithRoutingKeyAndCorrelationId() {
        brokerAnswers(true);
        MDC.put(MessageHeaders.MDC_CORRELATION_ID, "cid-42");

        publisher().publish(alert);

        ArgumentCaptor<MessagePostProcessor> postProcessor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        ArgumentCaptor<CorrelationData> data = ArgumentCaptor.forClass(CorrelationData.class);
        verify(rabbitTemplate).convertAndSend(eq(MessagingNames.ALERTS_EXCHANGE), eq("alert.webhook.temperature_above"),
                eq(alert), postProcessor.capture(), data.capture());
        assertThat(data.getValue().getId()).isEqualTo(alert.alertId().toString());

        Message message = postProcessor.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertThat((String) message.getMessageProperties().getHeader(MessageHeaders.AMQP_CORRELATION_ID)).isEqualTo("cid-42");
    }

    @Test
    void nackThrows() {
        brokerAnswers(false);

        assertThatThrownBy(() -> publisher().publish(alert))
                .isInstanceOf(AlertPublishException.class)
                .hasMessageContaining("rejected").hasMessageContaining("queue full");
    }

    @Test
    void missingConfirmThrowsAfterTheTimeout() {
        // No doAnswer: the mock does nothing, so the future is never completed.
        assertThatThrownBy(() -> publisher().publish(alert))
                .isInstanceOf(AlertPublishException.class)
                .hasMessageContaining("No broker confirm");
    }

    @Test
    void connectionFailureThrows() {
        doThrow(new AmqpConnectException(new java.net.ConnectException("refused")))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class),
                        any(MessagePostProcessor.class), any(CorrelationData.class));

        assertThatThrownBy(() -> publisher().publish(alert)).isInstanceOf(AlertPublishException.class);
    }
}
