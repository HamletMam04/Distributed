package com.weatheralert.notifier.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** REPOSITORY pattern. All lookups by alertId use the UNIQUE index on alert_id. */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /** The row of an earlier (failed) attempt, if any. */
    Optional<Notification> findByAlertId(UUID alertId);

    /** Idempotency check: was this alert already delivered? */
    boolean existsByAlertIdAndStatus(UUID alertId, NotificationStatus status);

    List<Notification> findByUserIdOrderByCreatedAtDesc(String userId);
}
