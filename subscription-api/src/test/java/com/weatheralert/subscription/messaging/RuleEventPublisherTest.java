package com.weatheralert.subscription.messaging;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.net.ConnectException;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RuleEventPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private RuleEventPublisher publisher;

    private final RuleChangedEvent event = new RuleChangedEvent(UUID.randomUUID(), RuleChangeType.UPDATED,
            UUID.randomUUID(), 2, "alice", "berlin", Condition.TEMPERATURE_ABOVE, 30,
            ChannelType.CONSOLE, null, true, Instant.parse("2026-07-14T12:00:00Z"));

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void sendsToRulesExchangeWithTypeSpecificRoutingKeyAndCorrelationHeader() {
        MDC.put(MessageHeaders.MDC_CORRELATION_ID, "cid-42");

        publisher.publish(event);

        ArgumentCaptor<MessagePostProcessor> postProcessor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(rabbitTemplate).convertAndSend(eq(MessagingNames.RULES_EXCHANGE), eq("rule.updated"), eq(event),
                postProcessor.capture());

        // Run the captured post-processor on a blank message and check that it added the header.
        Message message = postProcessor.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertThat((String) message.getMessageProperties().getHeader(MessageHeaders.AMQP_CORRELATION_ID))
                .isEqualTo("cid-42");
    }

    @Test
    void brokerFailureIsLoggedNotThrown() {
        doThrow(new AmqpConnectException(new ConnectException("refused")))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class), any(MessagePostProcessor.class));

        // The rule is already committed. The HTTP request must not fail because of the broker.
        assertThatCode(() -> publisher.publish(event)).doesNotThrowAnyException();
    }
}
