package com.weatheralert.evaluator.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AlertIdGeneratorTest {

    private final AlertIdGenerator generator = new AlertIdGenerator();

    @Test
    void sameRuleAndReadingGiveTheSameId() {
        UUID rule = UUID.randomUUID();
        UUID reading = UUID.randomUUID();

        assertThat(generator.alertId(rule, reading)).isEqualTo(generator.alertId(rule, reading));
    }

    @Test
    void idIsStableAcrossRunsAndMachines() {
        // Fixed inputs and a fixed expected value: if the algorithm ever changed, deduplication across
        // a deployment (old instance vs new instance) would silently break. This test would catch it.
        UUID rule = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID reading = UUID.fromString("00000000-0000-0000-0000-000000000002");

        assertThat(generator.alertId(rule, reading))
                .isEqualTo(UUID.fromString("dcc1285e-61ed-3d9c-96b7-5bfe91add464"));
        assertThat(generator.alertId(rule, reading).version()).isEqualTo(3); // name-based (MD5) UUID
    }

    @Test
    void differentReadingOrRuleGivesADifferentId() {
        UUID rule = UUID.randomUUID();
        UUID reading = UUID.randomUUID();

        assertThat(generator.alertId(rule, reading))
                .isNotEqualTo(generator.alertId(rule, UUID.randomUUID()))
                .isNotEqualTo(generator.alertId(UUID.randomUUID(), reading));
    }
}
