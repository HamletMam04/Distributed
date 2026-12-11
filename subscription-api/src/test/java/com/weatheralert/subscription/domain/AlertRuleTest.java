package com.weatheralert.subscription.domain;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AlertRuleTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T11:00:00Z");

    @ParameterizedTest
    @CsvSource({
            "Berlin,          berlin",
            "'  Berlin  ',    berlin",
            "'New   York',    new york",
            "SÃO PAULO,       são paulo",
    })
    void normalizesCityKey(String city, String expectedKey) {
        assertThat(AlertRule.normalizeCityKey(city)).isEqualTo(expectedKey);
    }

    @Test
    void newRuleIsActiveAndKeepsDisplayCity() {
        AlertRule rule = new AlertRule(UUID.randomUUID(), " alice ", " Berlin ", Condition.TEMPERATURE_ABOVE,
                30, ChannelType.WEBHOOK, " https://example.org/hook ", T0);

        assertThat(rule.isActive()).isTrue();
        assertThat(rule.getUserId()).isEqualTo("alice");
        assertThat(rule.getCity()).isEqualTo("Berlin");
        assertThat(rule.getCityKey()).isEqualTo("berlin");
        assertThat(rule.getChannelTarget()).isEqualTo("https://example.org/hook");
        assertThat(rule.getCreatedAt()).isEqualTo(T0);
        assertThat(rule.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void consoleChannelNeverStoresATarget() {
        AlertRule rule = new AlertRule(UUID.randomUUID(), "alice", "Berlin", Condition.TEMPERATURE_ABOVE,
                30, ChannelType.CONSOLE, "ignored", T0);

        assertThat(rule.getChannelTarget()).isNull();
    }

    @Test
    void updateReplacesFieldsRecomputesCityKeyAndKeepsCreatedAt() {
        AlertRule rule = new AlertRule(UUID.randomUUID(), "alice", "Berlin", Condition.TEMPERATURE_ABOVE,
                30, ChannelType.CONSOLE, null, T0);

        rule.update("Yerevan", Condition.WIND_SPEED_ABOVE, 50, ChannelType.EMAIL, "a@b.org", false, T1);

        assertThat(rule.getCityKey()).isEqualTo("yerevan");
        assertThat(rule.getCondition()).isEqualTo(Condition.WIND_SPEED_ABOVE);
        assertThat(rule.getThreshold()).isEqualTo(50);
        assertThat(rule.getChannelTarget()).isEqualTo("a@b.org");
        assertThat(rule.isActive()).isFalse();
        assertThat(rule.getCreatedAt()).isEqualTo(T0);
        assertThat(rule.getUpdatedAt()).isEqualTo(T1);
    }
}
