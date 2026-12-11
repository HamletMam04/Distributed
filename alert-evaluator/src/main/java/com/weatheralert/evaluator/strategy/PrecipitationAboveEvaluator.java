package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.springframework.stereotype.Component;

/** Strategy for {@link Condition#PRECIPITATION_ABOVE}: precipitation in mm strictly above the threshold. */
@Component
public class PrecipitationAboveEvaluator implements ConditionEvaluator {

    @Override
    public Condition condition() {
        return Condition.PRECIPITATION_ABOVE;
    }

    @Override
    public double actualValue(WeatherReadingMessage reading) {
        return reading.precipitationMm();
    }

    @Override
    public boolean isMet(double actual, double threshold) {
        return actual > threshold;
    }
}
