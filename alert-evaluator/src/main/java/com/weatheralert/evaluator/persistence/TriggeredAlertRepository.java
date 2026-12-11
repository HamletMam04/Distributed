package com.weatheralert.evaluator.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** REPOSITORY pattern: alert history. The derived query uses index idx_triggered_alert_user_time. */
public interface TriggeredAlertRepository extends JpaRepository<TriggeredAlert, UUID> {

    List<TriggeredAlert> findByUserIdOrderByTriggeredAtDesc(String userId);
}
