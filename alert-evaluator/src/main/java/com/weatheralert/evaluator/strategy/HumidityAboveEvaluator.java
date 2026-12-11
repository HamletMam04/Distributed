package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.springframework.stereotype.Component;

/** Strategy for {@link Condition#HUMIDITY_ABOVE}: relative humidity in % strictly above the threshold. */
@Component
public class HumidityAboveEvaluator implements ConditionEvaluator {

    @Override
    public Condition condition() {
        return Condition.HUMIDITY_ABOVE;
    }

    @Override
    public double actualValue(WeatherReadingMessage reading) {
        return reading.humidityPct();
    }

    @Override
    public boolean isMet(double actual, double threshold) {
        return actual > threshold;
    }
}
