package com.weatheralert.subscription.web;

import com.weatheralert.subscription.persistence.AlertRuleRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal endpoint for weather-poller: which cities have at least one active rule?
 *
 * <p>"Internal" because the gateway does NOT route {@code /internal/**}. Only containers inside the
 * Docker network can reach it.
 *
 * <p>It talks to the repository directly: this is a pure read with no business rule, so a service
 * method would only forward the call.
 */
@RestController
@RequestMapping("/internal")
public class InternalCityController {

    private final AlertRuleRepository repository;

    public InternalCityController(AlertRuleRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/cities")
    public List<String> activeCities() {
        return repository.findDistinctActiveCityKeys();
    }
}
