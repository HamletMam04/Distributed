package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.springframework.stereotype.Component;

/** Strategy for {@link Condition#TEMPERATURE_ABOVE}: temperature in °C strictly above the threshold. */
@Component
public class TemperatureAboveEvaluator implements ConditionEvaluator {

    @Override
    public Condition condition() {
        return Condition.TEMPERATURE_ABOVE;
    }

    @Override
    public double actualValue(WeatherReadingMessage reading) {
        return reading.temperatureC();
    }

    @Override
    public boolean isMet(double actual, double threshold) {
        return actual > threshold;
    }
}
