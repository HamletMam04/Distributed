package com.weatheralert.subscription.service;

import java.util.UUID;

/** Thrown when a rule id does not exist. GlobalExceptionHandler turns it into HTTP 404. */
public class RuleNotFoundException extends RuntimeException {

    public RuleNotFoundException(UUID id) {
        super("Alert rule " + id + " not found");
    }
}
