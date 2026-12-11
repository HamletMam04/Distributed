package com.weatheralert.evaluator.web;

import com.weatheralert.evaluator.persistence.TriggeredAlertRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Alert history of one user (UC-08). Read-only; the gateway will route {@code /api/alerts/**} here.
 *
 * <p>Calls the repository directly: there is no business logic between "HTTP" and "query", so a
 * service class in between would only forward the call. No {@code @Transactional} needed either: every
 * Spring Data repository method already runs in its own read-only transaction, and the entity has no
 * lazy associations that could be loaded later.
 *
 * <p>A missing {@code userId} → 400 problem+json, produced by Spring itself because
 * {@code spring.mvc.problemdetails.enabled} is true (application.yml).
 */
@RestController
@RequestMapping("/api/alerts")
public class AlertQueryController {

    private final TriggeredAlertRepository alerts;

    public AlertQueryController(TriggeredAlertRepository alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public List<AlertResponse> byUser(@RequestParam String userId) {
        return alerts.findByUserIdOrderByTriggeredAtDesc(userId.trim()).stream()
                .map(AlertResponse::from)
                .toList();
    }
}
