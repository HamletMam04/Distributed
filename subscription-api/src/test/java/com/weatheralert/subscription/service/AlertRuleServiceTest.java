package com.weatheralert.subscription.service;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.subscription.domain.AlertRule;
import com.weatheralert.subscription.persistence.AlertRuleRepository;
import com.weatheralert.subscription.web.CreateRuleRequest;
import com.weatheralert.subscription.web.UpdateRuleRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure unit test: no Spring context, no database. The repository and the event publisher are Mockito
 * mocks, and time is a fixed Clock.
 */
@ExtendWith(MockitoExtension.class)
class AlertRuleServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-14T12:00:00Z");

    @Mock
    private AlertRuleRepository repository;
    @Mock
    private ApplicationEventPublisher events;

    private AlertRuleService service;

    @BeforeEach
    void setUp() {
        service = new AlertRuleService(repository, events, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** Simulates what Hibernate does on flush: it assigns/increments the @Version field. */
    private void repositoryAssignsVersion(long version) {
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> {
            AlertRule rule = invocation.getArgument(0);
            ReflectionTestUtils.setField(rule, "version", version);
            return rule;
        });
    }

    private static AlertRule existingRule(long version) {
        AlertRule rule = new AlertRule(UUID.randomUUID(), "alice", "Berlin", Condition.TEMPERATURE_ABOVE,
                30, ChannelType.CONSOLE, null, NOW.minusSeconds(3600));
        ReflectionTestUtils.setField(rule, "version", version);
        return rule;
    }

    private RuleChangedEvent capturedEvent() {
        ArgumentCaptor<RuleChangedEvent> captor = ArgumentCaptor.forClass(RuleChangedEvent.class);
        verify(events).publishEvent(captor.capture());
        return captor.getValue();
    }

    @Test
    void createSavesRuleAndPublishesCreatedEventWithFullState() {
        repositoryAssignsVersion(0);

        AlertRule rule = service.create(new CreateRuleRequest("alice", "Berlin", Condition.TEMPERATURE_ABOVE,
                30.0, ChannelType.WEBHOOK, "https://example.org/hook"));

        RuleChangedEvent event = capturedEvent();
        assertThat(event.type()).isEqualTo(RuleChangeType.CREATED);
        assertThat(event.ruleId()).isEqualTo(rule.getId());
        assertThat(event.version()).isZero();
        assertThat(event.cityKey()).isEqualTo("berlin");
        assertThat(event.channelTarget()).isEqualTo("https://example.org/hook");
        assertThat(event.active()).isTrue();
        assertThat(event.occurredAt()).isEqualTo(NOW);
    }

    @Test
    void updatePublishesUpdatedEventWithNewVersion() {
        AlertRule rule = existingRule(2);
        when(repository.findById(rule.getId())).thenReturn(Optional.of(rule));
        repositoryAssignsVersion(3);

        service.update(rule.getId(), new UpdateRuleRequest("Yerevan", Condition.TEMPERATURE_BELOW, -5.0,
                ChannelType.CONSOLE, null, false));

        RuleChangedEvent event = capturedEvent();
        assertThat(event.type()).isEqualTo(RuleChangeType.UPDATED);
        assertThat(event.version()).isEqualTo(3);
        assertThat(event.cityKey()).isEqualTo("yerevan");
        assertThat(event.active()).isFalse();
    }

    @Test
    void deletePublishesDeletedEventWithVersionHigherThanLastUpdate() {
        AlertRule rule = existingRule(3);
        when(repository.findById(rule.getId())).thenReturn(Optional.of(rule));

        service.delete(rule.getId());

        verify(repository).delete(rule);
        RuleChangedEvent event = capturedEvent();
        assertThat(event.type()).isEqualTo(RuleChangeType.DELETED);
        assertThat(event.version()).isEqualTo(4);
    }

    @Test
    void unknownIdThrowsAndPublishesNothing() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(id)).isInstanceOf(RuleNotFoundException.class);
        verify(events, never()).publishEvent(any());
    }
}
