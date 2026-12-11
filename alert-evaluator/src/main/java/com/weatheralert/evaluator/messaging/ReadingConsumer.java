package com.weatheralert.evaluator.messaging;

import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.common.messaging.AbstractMessageConsumer;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import com.weatheralert.evaluator.service.EvaluationResult;
import com.weatheralert.evaluator.service.RuleEvaluationService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes weather readings from {@code alert-evaluator.readings} (Template Method, like RuleEventConsumer).
 *
 * <p>No {@code alreadyProcessed} override: a duplicate reading is already harmless. Rules that fired for it
 * are marked "triggered", so they do not fire again (edge trigger). And if the first attempt rolled back
 * after publishing, the repeated alert has the same deterministic id (architecture.md §6.6).
 */
@Component
public class ReadingConsumer extends AbstractMessageConsumer<WeatherReadingMessage> {

    private final RuleEvaluationService evaluation;

    public ReadingConsumer(RuleEvaluationService evaluation) {
        this.evaluation = evaluation;
    }

    @RabbitListener(queues = MessagingNames.EVALUATOR_READINGS_QUEUE)
    public void onMessage(WeatherReadingMessage reading,
                          @Header(name = MessageHeaders.AMQP_CORRELATION_ID, required = false) String correlationId) {
        consume(reading, correlationId);
    }

    @Override
    protected String messageId(WeatherReadingMessage reading) {
        return "reading " + reading.messageId() + " (" + reading.cityKey() + ")";
    }

    @Override
    protected void process(WeatherReadingMessage reading) {
        EvaluationResult result = evaluation.evaluate(reading);
        log.info("Reading {} for '{}': {} rule(s) checked, {} alert(s) fired, {} rearmed",
                reading.messageId(), reading.cityKey(), result.rulesChecked(), result.alertsFired(), result.rearmed());
    }
}
