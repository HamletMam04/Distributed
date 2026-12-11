package com.weatheralert.evaluator.service;

import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.evaluator.persistence.RuleReplica;
import com.weatheralert.evaluator.persistence.RuleReplicaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

/**
 * Keeps the rule replica in step with subscription-api (Event-Carried State Transfer).
 *
 * <p>The one rule: <b>apply an event only if its version is greater than the replica's.</b> That single
 * comparison handles duplicates (same version), out-of-order events (lower version) and deletes
 * (DELETED carries last version + 1).
 */
@Service
@Transactional
public class RuleReplicaService {

    private static final Logger log = LoggerFactory.getLogger(RuleReplicaService.class);

    private final RuleReplicaRepository repository;
    private final Clock clock;

    public RuleReplicaService(RuleReplicaRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** True if we already hold this version or a newer one. Used by RuleEventConsumer to skip the event early. */
    @Transactional(readOnly = true)
    public boolean isStale(RuleChangedEvent event) {
        return repository.findById(event.ruleId())
                .map(replica -> replica.isStale(event.version()))
                .orElse(false);
    }

    /**
     * Creates or updates the replica. Checks the version again: {@link #isStale} ran in an earlier,
     * separate transaction, and this method must be correct on its own, whoever calls it.
     *
     * <p>No explicit save for an existing replica: it was loaded in this transaction, so Hibernate
     * tracks it ("managed entity") and writes the changes with an UPDATE at commit (dirty checking).
     */
    public void apply(RuleChangedEvent event) {
        Optional<RuleReplica> existing = repository.findById(event.ruleId());
        if (existing.isEmpty()) {
            // First event for this rule. Usually CREATED; if it is UPDATED or DELETED (because the earlier
            // event was lost or arrives later), we still store it. For DELETED that creates a tombstone.
            repository.save(RuleReplica.fromEvent(event, clock.instant()));
            log.info("Replica of rule {} created from {} v{}", event.ruleId(), event.type(), event.version());
            return;
        }
        RuleReplica replica = existing.get();
        if (replica.isStale(event.version())) {
            log.info("Ignoring stale {} v{} for rule {} (replica has v{})",
                    event.type(), event.version(), event.ruleId(), replica.getSourceVersion());
            return;
        }
        replica.applyEvent(event, clock.instant());
        log.info("Replica of rule {} updated by {} to v{}", event.ruleId(), event.type(), event.version());
    }
}
