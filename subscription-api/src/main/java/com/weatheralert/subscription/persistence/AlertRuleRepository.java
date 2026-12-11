package com.weatheralert.subscription.persistence;

import com.weatheralert.subscription.domain.AlertRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

/**
 * REPOSITORY pattern (design-patterns.md §2.4).
 *
 * <p>Spring Data generates the implementation at start-up:
 * <ul>
 *   <li>{@code JpaRepository<AlertRule, UUID>} brings save, findById, delete, flush, ...</li>
 *   <li>{@code findByUserIdOrderByCreatedAtAsc} is a "derived query": Spring parses the method name
 *       into {@code ... where user_id = ? order by created_at asc}.</li>
 *   <li>{@code findDistinctActiveCityKeys} is too complex for a method name, so the JPQL is
 *       written explicitly. JPQL uses entity/field names (AlertRule, cityKey), not table/column names.</li>
 * </ul>
 */
public interface AlertRuleRepository extends JpaRepository<AlertRule, UUID> {

    List<AlertRule> findByUserIdOrderByCreatedAtAsc(String userId);

    /** Distinct city keys of all ACTIVE rules: the list of cities the poller must fetch. */
    @Query("select distinct r.cityKey from AlertRule r where r.active = true order by r.cityKey")
    List<String> findDistinctActiveCityKeys();
}
