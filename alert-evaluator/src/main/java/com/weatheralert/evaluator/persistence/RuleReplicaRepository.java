package com.weatheralert.evaluator.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * REPOSITORY pattern (design-patterns.md §2.4): collection-like access to replicas; Spring Data writes the SQL.
 *
 * <p>The method name IS the query: {@code findByCityKeyAndActiveTrue} →
 * {@code select ... from rule_replica where city_key = ? and active = true}.
 * Tombstones are always inactive, so they are never evaluated.
 */
public interface RuleReplicaRepository extends JpaRepository<RuleReplica, UUID> {

    List<RuleReplica> findByCityKeyAndActiveTrue(String cityKey);
}
