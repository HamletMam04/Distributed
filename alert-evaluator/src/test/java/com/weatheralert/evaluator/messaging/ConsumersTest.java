package com.weatheralert.evaluator.messaging;

import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.evaluator.service.EvaluationResult;
import com.weatheralert.evaluator.service.RuleEvaluationService;
import com.weatheralert.evaluator.service.RuleReplicaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static com.weatheralert.evaluator.TestData.created;
import static com.weatheralert.evaluator.TestData.reading;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The two consumers are thin: they plug the services into the Template Method from common. These tests check
 * that wiring. The template itself is tested in common (AbstractMessageConsumerTest).
 */
@ExtendWith(MockitoExtension.class)
class ConsumersTest {

    @Mock
    private RuleReplicaService replicas;
    @Mock
    private RuleEvaluationService evaluation;

    @Test
    void newRuleEventIsApplied() {
        RuleChangedEvent event = created(UUID.randomUUID());
        when(replicas.isStale(event)).thenReturn(false);

        new RuleEventConsumer(replicas).onMessage(event, "cid-1");

        verify(replicas).apply(event);
    }

    @Test
    void staleRuleEventIsSkipped() {
        RuleChangedEvent event = created(UUID.randomUUID());
        when(replicas.isStale(event)).thenReturn(true);

        new RuleEventConsumer(replicas).onMessage(event, null);

        verify(replicas, never()).apply(any());
    }

    @Test
    void readingIsEvaluated() {
        WeatherReadingMessage reading = reading(20.0);
        when(evaluation.evaluate(reading)).thenReturn(new EvaluationResult(0, 0, 0));

        new ReadingConsumer(evaluation).onMessage(reading, "cid-2");

        verify(evaluation).evaluate(reading);
    }
}
