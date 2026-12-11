package com.weatheralert.evaluator.persistence;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.weatheralert.evaluator.TestData.NOW;
import static com.weatheralert.evaluator.TestData.created;
import static com.weatheralert.evaluator.TestData.event;
import static com.weatheralert.evaluator.TestData.withChannel;
import static org.assertj.core.api.Assertions.assertThat;

/** The entity's own rules: copying events, version comparison, when the trigger state is reset. */
class RuleReplicaTest {

    private final UUID ruleId = UUID.randomUUID();

    /** A replica created from v0 that has already fired. */
    private RuleReplica triggeredReplica() {
        RuleReplica replica = RuleReplica.fromEvent(created(ruleId), NOW);
        replica.markTriggered();
        return replica;
    }

    @Test
    void fromEventCopiesTheWholeRule() {
        RuleReplica replica = RuleReplica.fromEvent(created(ruleId), NOW);

        assertThat(replica.getRuleId()).isEqualTo(ruleId);
        assertThat(replica.getCityKey()).isEqualTo("berlin");
        assertThat(replica.getCondition()).isEqualTo(Condition.TEMPERATURE_ABOVE);
        assertThat(replica.getThreshold()).isEqualTo(30.0);
        assertThat(replica.isActive()).isTrue();
        assertThat(replica.isDeleted()).isFalse();
        assertThat(replica.getSourceVersion()).isZero();
        assertThat(replica.isCurrentlyTriggered()).isFalse();
    }

    @Test
    void sameOrLowerVersionIsStale() {
        RuleReplica replica = RuleReplica.fromEvent(
                event(RuleChangeType.UPDATED, ruleId, 3, "berlin", Condition.TEMPERATURE_ABOVE, 30, true), NOW);

        assertThat(replica.isStale(2)).isTrue();
        assertThat(replica.isStale(3)).isTrue();   // duplicate
        assertThat(replica.isStale(4)).isFalse();
    }

    @Test
    void changingTheThresholdResetsTheTrigger() {
        RuleReplica replica = triggeredReplica();

        replica.applyEvent(event(RuleChangeType.UPDATED, ruleId, 1, "berlin", Condition.TEMPERATURE_ABOVE, 35, true), NOW);

        assertThat(replica.getThreshold()).isEqualTo(35.0);
        assertThat(replica.getSourceVersion()).isEqualTo(1);
        assertThat(replica.isCurrentlyTriggered()).isFalse();
    }

    @Test
    void changingTheCityOrConditionResetsTheTrigger() {
        RuleReplica city = triggeredReplica();
        city.applyEvent(event(RuleChangeType.UPDATED, ruleId, 1, "paris", Condition.TEMPERATURE_ABOVE, 30, true), NOW);
        assertThat(city.isCurrentlyTriggered()).isFalse();

        RuleReplica condition = triggeredReplica();
        condition.applyEvent(event(RuleChangeType.UPDATED, ruleId, 1, "berlin", Condition.HUMIDITY_ABOVE, 30, true), NOW);
        assertThat(condition.isCurrentlyTriggered()).isFalse();
    }

    @Test
    void changingOnlyTheChannelKeepsTheTrigger() {
        RuleReplica replica = triggeredReplica();

        replica.applyEvent(withChannel(created(ruleId), RuleChangeType.UPDATED, 1, ChannelType.EMAIL, "a@b.de"), NOW);

        assertThat(replica.getChannel()).isEqualTo(ChannelType.EMAIL);
        assertThat(replica.getChannelTarget()).isEqualTo("a@b.de");
        assertThat(replica.isCurrentlyTriggered()).isTrue();
    }

    @Test
    void reactivatingResetsTheTrigger() {
        RuleReplica replica = triggeredReplica();
        replica.applyEvent(event(RuleChangeType.UPDATED, ruleId, 1, "berlin", Condition.TEMPERATURE_ABOVE, 30, false), NOW);
        assertThat(replica.isActive()).isFalse();
        assertThat(replica.isCurrentlyTriggered()).isTrue(); // deactivating alone changes nothing

        replica.applyEvent(event(RuleChangeType.UPDATED, ruleId, 2, "berlin", Condition.TEMPERATURE_ABOVE, 30, true), NOW);

        assertThat(replica.isActive()).isTrue();
        assertThat(replica.isCurrentlyTriggered()).isFalse();
    }

    @Test
    void deleteTurnsTheReplicaIntoAnInactiveTombstone() {
        RuleReplica replica = RuleReplica.fromEvent(created(ruleId), NOW);
        // The DELETED event carries the rule's last data, including active = true.
        RuleChangedEvent deleted = event(RuleChangeType.DELETED, ruleId, 1, "berlin", Condition.TEMPERATURE_ABOVE, 30, true);

        replica.applyEvent(deleted, NOW);

        assertThat(replica.isDeleted()).isTrue();
        assertThat(replica.isActive()).isFalse();
        assertThat(replica.getSourceVersion()).isEqualTo(1);
        assertThat(replica.isStale(0)).isTrue(); // a late CREATED can no longer resurrect it
    }

    @Test
    void markTriggeredAndRearmToggleTheEdgeState() {
        RuleReplica replica = RuleReplica.fromEvent(created(ruleId), NOW);

        replica.markTriggered();
        assertThat(replica.isCurrentlyTriggered()).isTrue();
        replica.rearm();
        assertThat(replica.isCurrentlyTriggered()).isFalse();
    }
}
