package com.weatheralert.evaluator.strategy;

import com.weatheralert.common.message.Condition;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the {@link ConditionEvaluator} strategy for a {@link Condition}.
 *
 * <p>Spring injects EVERY bean that implements {@code ConditionEvaluator} into the constructor's list. So
 * adding a strategy class with {@code @Component} is enough to register it.
 *
 * <p><b>Fails fast:</b> if a {@code Condition} has no strategy, or two strategies claim the same one, the
 * constructor throws and the application does not start. A forgotten strategy is found at deployment,
 * not when the first reading with that condition arrives.
 *
 * <p>{@link EnumMap}: a map keyed by an enum, backed by an array indexed by the constant's position.
 * Faster and smaller than a HashMap.
 */
@Component
public class ConditionEvaluatorRegistry {

    private final Map<Condition, ConditionEvaluator> byCondition;

    public ConditionEvaluatorRegistry(List<ConditionEvaluator> evaluators) {
        Map<Condition, ConditionEvaluator> map = new EnumMap<>(Condition.class);
        for (ConditionEvaluator evaluator : evaluators) {
            ConditionEvaluator previous = map.put(evaluator.condition(), evaluator);
            if (previous != null) {
                throw new IllegalStateException("Two evaluators for " + evaluator.condition() + ": "
                        + previous.getClass().getSimpleName() + " and " + evaluator.getClass().getSimpleName());
            }
        }
        Set<Condition> missing = EnumSet.allOf(Condition.class);
        missing.removeAll(map.keySet());
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No ConditionEvaluator for " + missing);
        }
        this.byCondition = Collections.unmodifiableMap(map);
    }

    /** Never returns null: the constructor guaranteed that every condition has an evaluator. */
    public ConditionEvaluator forCondition(Condition condition) {
        return byCondition.get(condition);
    }
}
