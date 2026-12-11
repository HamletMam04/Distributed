package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.springframework.stereotype.Component;

/** Strategy for {@link Condition#TEMPERATURE_BELOW}: temperature in °C strictly below the threshold. */
@Component
public class TemperatureBelowEvaluator implements ConditionEvaluator {

    @Override
    public Condition condition() {
        return Condition.TEMPERATURE_BELOW;
    }

    @Override
    public double actualValue(WeatherReadingMessage reading) {
        return reading.temperatureC();
    }

    @Override
    public boolean isMet(double actual, double threshold) {
        return actual < threshold;
    }
}
