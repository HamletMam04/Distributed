package com.weatheralert.evaluator.service;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.evaluator.messaging.AlertPublishException;
import com.weatheralert.evaluator.messaging.AlertPublisher;
import com.weatheralert.evaluator.persistence.RuleReplica;
import com.weatheralert.evaluator.persistence.RuleReplicaRepository;
import com.weatheralert.evaluator.persistence.TriggeredAlert;
import com.weatheralert.evaluator.persistence.TriggeredAlertRepository;
import com.weatheralert.evaluator.strategy.ConditionEvaluatorRegistry;
import com.weatheralert.evaluator.strategy.HumidityAboveEvaluator;
import com.weatheralert.evaluator.strategy.PrecipitationAboveEvaluator;
import com.weatheralert.evaluator.strategy.TemperatureAboveEvaluator;
import com.weatheralert.evaluator.strategy.TemperatureBelowEvaluator;
import com.weatheralert.evaluator.strategy.WindSpeedAboveEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.weatheralert.evaluator.TestData.NOW;
import static com.weatheralert.evaluator.TestData.created;
import static com.weatheralert.evaluator.TestData.event;
import static com.weatheralert.evaluator.TestData.reading;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Edge-trigger logic (ADR-05). Repositories and publisher are mocks; the strategies, registry and id
 * generator are the real classes (they are pure logic, so there is nothing to gain by mocking them).
 */
@ExtendWith(MockitoExtension.class)
class RuleEvaluationServiceTest {

    @Mock
    private RuleReplicaRepository rules;
    @Mock
    private TriggeredAlertRepository alerts;
    @Mock
    private AlertPublisher publisher;

    private final AlertIdGenerator ids = new AlertIdGenerator();
    private RuleEvaluationService service;
    private RuleReplica rule;

    @BeforeEach
    void setUp() {
        ConditionEvaluatorRegistry registry = new ConditionEvaluatorRegistry(List.of(
                new TemperatureAboveEvaluator(), new TemperatureBelowEvaluator(), new WindSpeedAboveEvaluator(),
                new PrecipitationAboveEvaluator(), new HumidityAboveEvaluator()));
        service = new RuleEvaluationService(rules, alerts, registry, publisher, ids, Clock.fixed(NOW, ZoneOffset.UTC));

        rule = RuleReplica.fromEvent(created(UUID.randomUUID()), NOW); // Berlin, temperature above 30
        // lenient(): Mockito's strict mode fails a test that never uses a stub. The Paris test does not use
        // this Berlin stub, which is fine here, so this one stub is exempt.
        lenient().when(rules.findByCityKeyAndActiveTrue("berlin")).thenReturn(List.of(rule));
    }

    @Test
    void conditionBecomingTrueFiresOnce() {
        WeatherReadingMessage hot = reading(32.4);

        EvaluationResult result = service.evaluate(hot);

        assertThat(result).isEqualTo(new EvaluationResult(1, 1, 0));
        assertThat(rule.isCurrentlyTriggered()).isTrue();

        ArgumentCaptor<AlertTriggeredMessage> sent = ArgumentCaptor.forClass(AlertTriggeredMessage.class);
        verify(publisher).publish(sent.capture());
        assertThat(sent.getValue().alertId()).isEqualTo(ids.alertId(rule.getRuleId(), hot.messageId()));
        assertThat(sent.getValue().actualValue()).isEqualTo(32.4);
        assertThat(sent.getValue().triggeredAt()).isEqualTo(NOW);
        verify(alerts).save(any(TriggeredAlert.class));
    }

    @Test
    void conditionStayingTrueDoesNotFireAgain() {
        service.evaluate(reading(32.4));
        EvaluationResult second = service.evaluate(reading(33.0));

        assertThat(second).isEqualTo(new EvaluationResult(1, 0, 0));
        verify(publisher, times(1)).publish(any());
    }

    @Test
    void conditionBecomingFalseRearmsAndTheNextRiseFiresAgain() {
        service.evaluate(reading(32.4));                     // fire

        EvaluationResult cool = service.evaluate(reading(25.0));
        assertThat(cool).isEqualTo(new EvaluationResult(1, 0, 1));
        assertThat(rule.isCurrentlyTriggered()).isFalse();

        service.evaluate(reading(31.0));                     // fire again
        verify(publisher, times(2)).publish(any());
    }

    @Test
    void valueEqualToThresholdDoesNothing() {
        EvaluationResult result = service.evaluate(reading(30.0));

        assertThat(result).isEqualTo(new EvaluationResult(1, 0, 0));
        verify(publisher, never()).publish(any());
        verify(alerts, never()).save(any());
    }

    @Test
    void cityWithoutActiveRulesChecksNothing() {
        when(rules.findByCityKeyAndActiveTrue("paris")).thenReturn(List.of());

        EvaluationResult result = service.evaluate(reading(UUID.randomUUID(), "paris", 40.0));

        assertThat(result).isEqualTo(new EvaluationResult(0, 0, 0));
        verify(publisher, never()).publish(any());
    }

    @Test
    void eachRuleUsesItsOwnStrategy() {
        RuleReplica cold = RuleReplica.fromEvent(
                event(RuleChangeType.CREATED, UUID.randomUUID(), 0, "berlin", Condition.TEMPERATURE_BELOW, 0, true), NOW);
        when(rules.findByCityKeyAndActiveTrue("berlin")).thenReturn(List.of(rule, cold));

        EvaluationResult result = service.evaluate(reading(-3.0));   // cold, not hot

        assertThat(result).isEqualTo(new EvaluationResult(2, 1, 0));
        assertThat(cold.isCurrentlyTriggered()).isTrue();
        assertThat(rule.isCurrentlyTriggered()).isFalse();
    }

    @Test
    void publishFailurePropagatesSoTheTransactionRollsBack() {
        doThrow(new AlertPublishException("broker down")).when(publisher).publish(any());

        assertThatThrownBy(() -> service.evaluate(reading(32.4))).isInstanceOf(AlertPublishException.class);
        // The flag was not set in memory; in production the rollback would also undo the alert row.
        assertThat(rule.isCurrentlyTriggered()).isFalse();
    }
}
