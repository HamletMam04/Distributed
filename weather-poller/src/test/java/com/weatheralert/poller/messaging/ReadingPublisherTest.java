package com.weatheralert.poller.messaging;

import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReadingPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void publishesToTheReadingsExchangeWithCitySlugAndCycleCorrelationId() {
        WeatherReadingMessage reading = new WeatherReadingMessage(UUID.randomUUID(), "new york", "New York",
                40.7, -74.0, 20, 5, 0, 50, Instant.EPOCH, Instant.EPOCH);
        MDC.put(MessageHeaders.MDC_CORRELATION_ID, "cycle-1");

        new ReadingPublisher(rabbitTemplate).publish(reading);

        ArgumentCaptor<MessagePostProcessor> postProcessor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(rabbitTemplate).convertAndSend(eq(MessagingNames.READINGS_EXCHANGE), eq("reading.new-york"),
                eq(reading), postProcessor.capture());
        Message message = postProcessor.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertThat((String) message.getMessageProperties().getHeader(MessageHeaders.AMQP_CORRELATION_ID)).isEqualTo("cycle-1");
    }
}
