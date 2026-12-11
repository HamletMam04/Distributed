package com.weatheralert.subscription.web;

import com.weatheralert.subscription.domain.AlertRule;
import com.weatheralert.subscription.service.AlertRuleService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * The public REST API for alert rules (architecture.md §7.2).
 *
 * <p>Deliberately thin: translate HTTP ↔ Java and delegate. No business logic here.
 * {@code @Valid} triggers Bean Validation. On failure Spring throws MethodArgumentNotValidException
 * BEFORE this method runs, and GlobalExceptionHandler turns it into a 400.
 */
@RestController
@RequestMapping("/api/rules")
public class AlertRuleController {

    private final AlertRuleService service;

    public AlertRuleController(AlertRuleService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<RuleResponse> create(@Valid @RequestBody CreateRuleRequest request) {
        AlertRule rule = service.create(request);
        // A RELATIVE Location ("/api/rules/{id}") is valid HTTP and stays correct behind the gateway.
        // An absolute one would contain this service's internal host name.
        return ResponseEntity.created(URI.create("/api/rules/" + rule.getId()))
                .body(RuleResponse.from(rule));
    }

    @GetMapping
    public List<RuleResponse> listByUser(@RequestParam String userId) {
        return service.findByUser(userId).stream().map(RuleResponse::from).toList();
    }

    @GetMapping("/{id}")
    public RuleResponse get(@PathVariable UUID id) {
        return RuleResponse.from(service.get(id));
    }

    @PutMapping("/{id}")
    public RuleResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateRuleRequest request) {
        return RuleResponse.from(service.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
