package com.weatheralert.subscription.persistence;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.subscription.domain.AlertRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test against a REAL PostgreSQL started by Testcontainers. Run with {@code mvn verify}.
 *
 * <ul>
 *   <li>{@code @DataJpaTest}: starts only JPA + Flyway, and rolls back after each test.</li>
 *   <li>{@code @AutoConfigureTestDatabase(replace = NONE)}: don't swap in an embedded H2 database. We want
 *       the real Postgres, so Flyway's SQL and Hibernate's schema validation are tested for real.</li>
 *   <li>{@code @ServiceConnection}: Spring Boot reads the container's JDBC URL, user and password itself.</li>
 *   <li>{@code disabledWithoutDocker = true}: on a machine without Docker the test is SKIPPED, not failed.</li>
 * </ul>
 * If this test starts at all, Flyway's V1 migration ran and Hibernate validated the entity against it.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class AlertRuleRepositoryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private AlertRuleRepository repository;

    private static AlertRule rule(String userId, String city, Instant createdAt) {
        return new AlertRule(UUID.randomUUID(), userId, city, Condition.TEMPERATURE_ABOVE, 30,
                ChannelType.CONSOLE, null, createdAt);
    }

    @Test
    void assignsVersionZeroOnInsert() {
        AlertRule saved = repository.saveAndFlush(rule("alice", "Berlin", Instant.now()));

        assertThat(saved.getVersion()).isZero();
    }

    @Test
    void findsDistinctCityKeysOfActiveRulesOnly() {
        Instant now = Instant.now();
        repository.save(rule("alice", "Berlin", now));
        repository.save(rule("bob", " berlin ", now));        // same city key → listed once
        AlertRule inactive = rule("carol", "Yerevan", now);
        inactive.update("Yerevan", Condition.TEMPERATURE_ABOVE, 30, ChannelType.CONSOLE, null, false, now);
        repository.save(inactive);                           // inactive → not listed
        repository.flush();

        assertThat(repository.findDistinctActiveCityKeys()).containsExactly("berlin");
    }

    @Test
    void listsRulesOfOneUserOldestFirst() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        repository.save(rule("alice", "Paris", t0.plusSeconds(60)));
        repository.save(rule("alice", "Berlin", t0));
        repository.save(rule("bob", "Rome", t0));
        repository.flush();

        assertThat(repository.findByUserIdOrderByCreatedAtAsc("alice"))
                .extracting(AlertRule::getCity)
                .containsExactly("Berlin", "Paris");
    }
}
