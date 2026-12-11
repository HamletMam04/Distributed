package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.springframework.stereotype.Component;

/** Strategy for {@link Condition#WIND_SPEED_ABOVE}: wind speed in km/h strictly above the threshold. */
@Component
public class WindSpeedAboveEvaluator implements ConditionEvaluator {

    @Override
    public Condition condition() {
        return Condition.WIND_SPEED_ABOVE;
    }

    @Override
    public double actualValue(WeatherReadingMessage reading) {
        return reading.windSpeedKmh();
    }

    @Override
    public boolean isMet(double actual, double threshold) {
        return actual > threshold;
    }
}
