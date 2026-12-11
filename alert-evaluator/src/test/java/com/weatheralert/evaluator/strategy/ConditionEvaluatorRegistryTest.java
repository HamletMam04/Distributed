package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class ConditionEvaluatorRegistryTest {

    private static List<ConditionEvaluator> allFive() {
        return new ArrayList<>(List.of(new TemperatureAboveEvaluator(), new TemperatureBelowEvaluator(),
                new WindSpeedAboveEvaluator(), new PrecipitationAboveEvaluator(), new HumidityAboveEvaluator()));
    }

    @Test
    void findsTheStrategyForEveryCondition() {
        ConditionEvaluatorRegistry registry = new ConditionEvaluatorRegistry(allFive());

        for (Condition condition : Condition.values()) {
            assertThat(registry.forCondition(condition).condition()).isEqualTo(condition);
        }
    }

    @Test
    void refusesToStartWhenAConditionHasNoStrategy() {
        List<ConditionEvaluator> evaluators = allFive();
        evaluators.removeIf(e -> e.condition() == Condition.HUMIDITY_ABOVE);

        assertThatIllegalStateException()
                .isThrownBy(() -> new ConditionEvaluatorRegistry(evaluators))
                .withMessageContaining("HUMIDITY_ABOVE");
    }

    @Test
    void refusesToStartWhenTwoStrategiesClaimTheSameCondition() {
        List<ConditionEvaluator> evaluators = allFive();
        evaluators.add(new TemperatureAboveEvaluator());

        assertThatIllegalStateException()
                .isThrownBy(() -> new ConditionEvaluatorRegistry(evaluators))
                .withMessageContaining("Two evaluators for TEMPERATURE_ABOVE");
    }
}
