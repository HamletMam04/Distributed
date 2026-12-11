package com.weatheralert.poller.messaging;

import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * PUBLISH/SUBSCRIBE, publisher side: a reading is a FACT ("Berlin, 13:00, 32.4 °C"). The poller does not
 * know or care who evaluates it.
 *
 * <p>Routing key {@code reading.<slug>}, e.g. {@code reading.new-york}: today the evaluator binds
 * {@code reading.#} (all), but a future "Berlin dashboard" could bind just {@code reading.berlin}.
 *
 * <p>Errors (broker down) are NOT caught here: PollingService counts the city as failed for this cycle.
 */
@Component
public class ReadingPublisher {

    private static final Logger log = LoggerFactory.getLogger(ReadingPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public ReadingPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publish(WeatherReadingMessage reading) {
        String correlationId = MDC.get(MessageHeaders.MDC_CORRELATION_ID);   // the poll cycle's id
        String routingKey = MessagingNames.readingKey(reading.cityKey());
        rabbitTemplate.convertAndSend(MessagingNames.READINGS_EXCHANGE, routingKey, reading, message -> {
            if (correlationId != null) {
                message.getMessageProperties().setHeader(MessageHeaders.AMQP_CORRELATION_ID, correlationId);
            }
            return message;
        });
        log.info("Published reading {} ({}: {} °C, wind {} km/h, rain {} mm, humidity {} %)",
                reading.messageId(), routingKey, reading.temperatureC(), reading.windSpeedKmh(),
                reading.precipitationMm(), reading.humidityPct());
    }
}
