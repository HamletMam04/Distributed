package com.weatheralert.evaluator.service;

import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.evaluator.messaging.AlertPublisher;
import com.weatheralert.evaluator.persistence.RuleReplica;
import com.weatheralert.evaluator.persistence.RuleReplicaRepository;
import com.weatheralert.evaluator.persistence.TriggeredAlert;
import com.weatheralert.evaluator.persistence.TriggeredAlertRepository;
import com.weatheralert.evaluator.strategy.ConditionEvaluator;
import com.weatheralert.evaluator.strategy.ConditionEvaluatorRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Evaluates one reading against every active rule of its city (use case UC-06), with EDGE TRIGGERING (ADR-05).
 *
 * <p>Edge trigger means: notify when the condition BECOMES true, not on every reading while it stays true.
 * <pre>
 *   condition met?   currentlyTriggered?   action
 *   yes              no                    fire alert, mark triggered
 *   yes              yes                   nothing (already notified)
 *   no               yes                   rearm (next "yes" fires again)
 *   no               no                    nothing
 * </pre>
 *
 * <p><b>One transaction per reading.</b> Trigger flags, alert rows and the alert publications (which wait
 * for the broker's confirm, see AlertPublisher) succeed or fail together. If anything throws, every flag
 * change is rolled back and the reading is retried. Alerts already published in the failed attempt are
 * published again with the same ids, which the notifier ignores.
 */
@Service
@Transactional
public class RuleEvaluationService {

    private final RuleReplicaRepository rules;
    private final TriggeredAlertRepository alerts;
    private final ConditionEvaluatorRegistry registry;
    private final AlertPublisher publisher;
    private final AlertIdGenerator ids;
    private final Clock clock;

    public RuleEvaluationService(RuleReplicaRepository rules, TriggeredAlertRepository alerts,
                                 ConditionEvaluatorRegistry registry, AlertPublisher publisher,
                                 AlertIdGenerator ids, Clock clock) {
        this.rules = rules;
        this.alerts = alerts;
        this.registry = registry;
        this.publisher = publisher;
        this.ids = ids;
        this.clock = clock;
    }

    public EvaluationResult evaluate(WeatherReadingMessage reading) {
        List<RuleReplica> candidates = rules.findByCityKeyAndActiveTrue(reading.cityKey());
        int fired = 0;
        int rearmed = 0;
        for (RuleReplica rule : candidates) {
            // Strategy pattern: the registry hands us the right evaluator; no switch on the condition here.
            ConditionEvaluator evaluator = registry.forCondition(rule.getCondition());
            double actual = evaluator.actualValue(reading);
            boolean met = evaluator.isMet(actual, rule.getThreshold());

            if (met && !rule.isCurrentlyTriggered()) {
                fire(rule, reading, actual);
                rule.markTriggered();
                fired++;
            } else if (!met && rule.isCurrentlyTriggered()) {
                rule.rearm();
                rearmed++;
            }
            // The flag changes are written at commit by Hibernate's dirty checking (the rules are managed entities).
        }
        return new EvaluationResult(candidates.size(), fired, rearmed);
    }

    private void fire(RuleReplica rule, WeatherReadingMessage reading, double actual) {
        TriggeredAlert alert = new TriggeredAlert(
                ids.alertId(rule.getRuleId(), reading.messageId()), rule, reading, actual, clock.instant());
        // save() with an id that is already set: Spring Data calls merge(), i.e. SELECT then INSERT, or UPDATE
        // if the row exists. That makes a re-evaluation of the same reading harmless here as well.
        alerts.save(alert);
        publisher.publish(alert.toMessage(rule));
    }
}
