package com.weatheralert.subscription.service;

import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.subscription.domain.AlertRule;
import com.weatheralert.subscription.persistence.AlertRuleRepository;
import com.weatheralert.subscription.web.CreateRuleRequest;
import com.weatheralert.subscription.web.UpdateRuleRequest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Use cases UC-01..UC-04: create, read, update and delete alert rules.
 *
 * <p><b>How a change reaches RabbitMQ</b>, and why it happens in two steps:
 * <ol>
 *   <li>Inside the transaction, this service publishes a {@link RuleChangedEvent} as an IN-PROCESS
 *       Spring application event ({@link ApplicationEventPublisher}). Nothing leaves the JVM yet.</li>
 *   <li>{@code RuleEventPublisher} listens with {@code @TransactionalEventListener(AFTER_COMMIT)}.
 *       Spring holds the event until the database transaction has committed, and only then sends it
 *       to RabbitMQ. If the transaction rolls back, the event is discarded. So other services are
 *       never told about a change that did not happen.</li>
 * </ol>
 *
 * <p>{@code @Transactional} on the class: every public method runs in one database transaction.
 * Read-only methods override it with {@code readOnly = true}, which lets Hibernate skip dirty checking.
 */
@Service
@Transactional
public class AlertRuleService {

    private final AlertRuleRepository repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    // Constructor injection: dependencies are final and the class is easy to construct in unit tests.
    // With a single constructor, Spring needs no @Autowired.
    public AlertRuleService(AlertRuleRepository repository, ApplicationEventPublisher events, Clock clock) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
    }

    public AlertRule create(CreateRuleRequest request) {
        AlertRule rule = new AlertRule(UUID.randomUUID(), request.userId(), request.city(),
                request.condition(), request.threshold(), request.channel(), request.channelTarget(),
                clock.instant());
        // saveAndFlush (not save): flush sends the INSERT now, so Hibernate assigns version = 0
        // and the event below can carry it.
        AlertRule saved = repository.saveAndFlush(rule);
        events.publishEvent(toEvent(saved, RuleChangeType.CREATED, saved.getVersion()));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<AlertRule> findByUser(String userId) {
        return repository.findByUserIdOrderByCreatedAtAsc(userId.trim());
    }

    @Transactional(readOnly = true)
    public AlertRule get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new RuleNotFoundException(id));
    }

    public AlertRule update(UUID id, UpdateRuleRequest request) {
        AlertRule rule = get(id);
        rule.update(request.city(), request.condition(), request.threshold(), request.channel(),
                request.channelTarget(), request.activeOrDefault(), clock.instant());
        // flush → UPDATE ... SET version = version + 1 WHERE id = ? AND version = ?
        AlertRule saved = repository.saveAndFlush(rule);
        events.publishEvent(toEvent(saved, RuleChangeType.UPDATED, saved.getVersion()));
        return saved;
    }

    public void delete(UUID id) {
        AlertRule rule = get(id);
        repository.delete(rule);
        // A delete is one more change. Its version must be HIGHER than the last update's, otherwise
        // the evaluator ("apply only if event.version > known version") would ignore it.
        events.publishEvent(toEvent(rule, RuleChangeType.DELETED, rule.getVersion() + 1));
    }

    private RuleChangedEvent toEvent(AlertRule rule, RuleChangeType type, long version) {
        return new RuleChangedEvent(
                UUID.randomUUID(), type, rule.getId(), version,
                rule.getUserId(), rule.getCityKey(), rule.getCondition(), rule.getThreshold(),
                rule.getChannel(), rule.getChannelTarget(), rule.isActive(),
                clock.instant());
    }
}
