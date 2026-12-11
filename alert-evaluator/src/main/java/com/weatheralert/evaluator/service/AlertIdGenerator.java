package com.weatheralert.evaluator.service;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Deterministic alert ids (architecture.md §6.6, ADR-06).
 *
 * <p>{@code UUID.nameUUIDFromBytes} builds a type-3 UUID from an MD5 hash of the input bytes. Same input,
 * same UUID, on every machine, every time. So if the same reading is evaluated twice (redelivery,
 * retry), the alert gets the SAME id both times, and the notifier recognises the second one as a
 * duplicate. A random id would make duplicates undetectable.
 *
 * <p>MD5 is not used for security here, only as a stable fingerprint. Collisions between two different
 * (rule, reading) pairs are practically impossible.
 */
@Component
public class AlertIdGenerator {

    public UUID alertId(UUID ruleId, UUID readingMessageId) {
        String key = ruleId + ":" + readingMessageId;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }
}
