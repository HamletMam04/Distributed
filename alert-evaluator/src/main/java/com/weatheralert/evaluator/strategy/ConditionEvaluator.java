package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.WeatherReadingMessage;

/**
 * STRATEGY pattern (design-patterns.md §2.5): one implementation per {@link Condition}.
 *
 * <p>Instead of a {@code switch (condition)} in the evaluation service, each condition is its own small
 * class. A new condition = a new enum constant + a new class. No existing class changes (Open/Closed).
 * {@link ConditionEvaluatorRegistry} refuses to start if the second step is forgotten.
 *
 * <p>The work is split in two methods so the service can store and publish the measured value
 * ({@code actualValue}) and not only the yes/no answer.
 */
public interface ConditionEvaluator {

    /** The condition this strategy handles. Used by the registry as the map key. */
    Condition condition();

    /** Picks the measured value this condition looks at, e.g. the temperature. */
    double actualValue(WeatherReadingMessage reading);

    /** Compares it with the rule's threshold. "Above"/"below" are STRICT: equal does not fire. */
    boolean isMet(double actual, double threshold);
}
