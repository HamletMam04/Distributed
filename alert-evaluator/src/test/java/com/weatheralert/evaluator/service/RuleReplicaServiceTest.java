package com.weatheralert.evaluator.service;

import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.evaluator.persistence.RuleReplica;
import com.weatheralert.evaluator.persistence.RuleReplicaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static com.weatheralert.evaluator.TestData.NOW;
import static com.weatheralert.evaluator.TestData.created;
import static com.weatheralert.evaluator.TestData.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Version handling of the replica, with a mocked repository (no database). */
@ExtendWith(MockitoExtension.class)
class RuleReplicaServiceTest {

    @Mock
    private RuleReplicaRepository repository;

    private RuleReplicaService service() {
        return new RuleReplicaService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private final UUID ruleId = UUID.randomUUID();

    @Test
    void firstEventCreatesTheReplica() {
        when(repository.findById(ruleId)).thenReturn(Optional.empty());

        service().apply(created(ruleId));

        ArgumentCaptor<RuleReplica> saved = ArgumentCaptor.forClass(RuleReplica.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getRuleId()).isEqualTo(ruleId);
        assertThat(saved.getValue().getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void newerEventUpdatesTheLoadedReplicaWithoutAnExplicitSave() {
        RuleReplica replica = RuleReplica.fromEvent(created(ruleId), NOW);
        when(repository.findById(ruleId)).thenReturn(Optional.of(replica));

        service().apply(event(RuleChangeType.UPDATED, ruleId, 1, "berlin", Condition.TEMPERATURE_ABOVE, 35, true));

        assertThat(replica.getThreshold()).isEqualTo(35.0);
        assertThat(replica.getSourceVersion()).isEqualTo(1);
        verify(repository, never()).save(any()); // dirty checking writes it at commit
    }

    @Test
    void staleEventChangesNothing() {
        RuleReplica replica = RuleReplica.fromEvent(
                event(RuleChangeType.UPDATED, ruleId, 2, "berlin", Condition.TEMPERATURE_ABOVE, 35, true), NOW);
        when(repository.findById(ruleId)).thenReturn(Optional.of(replica));

        service().apply(event(RuleChangeType.UPDATED, ruleId, 1, "berlin", Condition.TEMPERATURE_ABOVE, 99, true));

        assertThat(replica.getThreshold()).isEqualTo(35.0);
        assertThat(replica.getSourceVersion()).isEqualTo(2);
    }

    @Test
    void deleteOfAnUnknownRuleStoresATombstone() {
        // CREATED was lost or is still on its way; DELETED arrives first.
        when(repository.findById(ruleId)).thenReturn(Optional.empty());

        service().apply(event(RuleChangeType.DELETED, ruleId, 1, "berlin", Condition.TEMPERATURE_ABOVE, 30, true));

        ArgumentCaptor<RuleReplica> saved = ArgumentCaptor.forClass(RuleReplica.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().isDeleted()).isTrue();
        assertThat(saved.getValue().isActive()).isFalse();
        assertThat(saved.getValue().isStale(0)).isTrue(); // the late CREATED will be ignored
    }

    @Test
    void isStaleComparesWithTheStoredVersion() {
        when(repository.findById(ruleId)).thenReturn(Optional.of(RuleReplica.fromEvent(created(ruleId), NOW)));

        assertThat(service().isStale(created(ruleId))).isTrue();
        assertThat(service().isStale(event(RuleChangeType.UPDATED, ruleId, 1, "berlin",
                Condition.TEMPERATURE_ABOVE, 30, true))).isFalse();
    }

    @Test
    void unknownRuleIsNeverStale() {
        when(repository.findById(ruleId)).thenReturn(Optional.empty());

        assertThat(service().isStale(created(ruleId))).isFalse();
    }
}
