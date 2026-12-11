package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The five strategies. The important cases are the BOUNDARIES: equal to the threshold must NOT fire.
 * Plain JUnit, no Spring: the strategies are ordinary objects.
 */
class ConditionEvaluatorsTest {

    /** Each measured value is different, so a strategy reading the wrong field would be caught. */
    private static final WeatherReadingMessage READING = new WeatherReadingMessage(
            UUID.randomUUID(), "berlin", "Berlin", 52.52, 13.41,
            21.5, 33.0, 1.2, 87.0, Instant.EPOCH, Instant.EPOCH);

    @Test
    void eachStrategyReadsItsOwnField() {
        assertThat(new TemperatureAboveEvaluator().actualValue(READING)).isEqualTo(21.5);
        assertThat(new TemperatureBelowEvaluator().actualValue(READING)).isEqualTo(21.5);
        assertThat(new WindSpeedAboveEvaluator().actualValue(READING)).isEqualTo(33.0);
        assertThat(new PrecipitationAboveEvaluator().actualValue(READING)).isEqualTo(1.2);
        assertThat(new HumidityAboveEvaluator().actualValue(READING)).isEqualTo(87.0);
    }

    @Test
    void eachStrategyDeclaresItsCondition() {
        List<ConditionEvaluator> all = List.of(new TemperatureAboveEvaluator(), new TemperatureBelowEvaluator(),
                new WindSpeedAboveEvaluator(), new PrecipitationAboveEvaluator(), new HumidityAboveEvaluator());
        assertThat(all).extracting(ConditionEvaluator::condition).containsExactly(
                Condition.TEMPERATURE_ABOVE, Condition.TEMPERATURE_BELOW, Condition.WIND_SPEED_ABOVE,
                Condition.PRECIPITATION_ABOVE, Condition.HUMIDITY_ABOVE);
    }

    /** One row per case: actual, threshold, expected. "Above" strategies share the same comparison. */
    @ParameterizedTest(name = "{0} above {1} → {2}")
    @CsvSource({
            "30.1, 30.0, true",
            "30.0, 30.0, false",   // boundary: equal does not fire
            "29.9, 30.0, false",
            "-4.0, -5.0, true"     // negative values work too
    })
    void aboveIsStrict(double actual, double threshold, boolean expected) {
        assertThat(new TemperatureAboveEvaluator().isMet(actual, threshold)).isEqualTo(expected);
        assertThat(new WindSpeedAboveEvaluator().isMet(actual, threshold)).isEqualTo(expected);
        assertThat(new PrecipitationAboveEvaluator().isMet(actual, threshold)).isEqualTo(expected);
        assertThat(new HumidityAboveEvaluator().isMet(actual, threshold)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} below {1} → {2}")
    @CsvSource({
            "-0.1, 0.0, true",
            "0.0, 0.0, false",     // boundary
            "0.1, 0.0, false"
    })
    void belowIsStrict(double actual, double threshold, boolean expected) {
        assertThat(new TemperatureBelowEvaluator().isMet(actual, threshold)).isEqualTo(expected);
    }
}
