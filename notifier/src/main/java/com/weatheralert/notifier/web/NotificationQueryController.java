package com.weatheralert.notifier.web;

import com.weatheralert.notifier.persistence.NotificationRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Notification history of one user (UC-08): what was sent, where, with which result and how many attempts.
 * Read-only, same structure as alert-evaluator's AlertQueryController.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationQueryController {

    private final NotificationRepository repository;

    public NotificationQueryController(NotificationRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<NotificationResponse> byUser(@RequestParam String userId) {
        return repository.findByUserIdOrderByCreatedAtDesc(userId.trim()).stream()
                .map(NotificationResponse::from)
                .toList();
    }
}
