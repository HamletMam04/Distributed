package com.weatheralert.poller.service;

import com.weatheralert.common.message.CityKeys;
import com.weatheralert.poller.config.PollerProperties;
import com.weatheralert.poller.persistence.TrackedCity;
import com.weatheralert.poller.persistence.TrackedCityRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Maintains {@code tracked_city} as the "last known city list" (FR-08). */
@Service
public class TrackedCityService {

    private final TrackedCityRepository repository;
    private final PollerProperties properties;
    private final Clock clock;

    public TrackedCityService(TrackedCityRepository repository, PollerProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * subscription-api answered: remember every listed city as "seen active now" (insert new ones).
     * Keys are normalised again (cheap) and de-duplicated, in case the list ever contains "Berlin" and "berlin".
     *
     * @return the normalised keys, in the original order
     */
    @Transactional
    public List<String> recordActive(List<String> cityKeys) {
        Instant now = clock.instant();
        Set<String> keys = new LinkedHashSet<>();
        cityKeys.forEach(key -> keys.add(CityKeys.normalize(key)));
        for (String key : keys) {
            repository.findById(key).ifPresentOrElse(
                    city -> city.seenActive(now),                       // managed entity: UPDATE at commit
                    () -> repository.save(new TrackedCity(key, now)));  // INSERT
        }
        return List.copyOf(keys);
    }

    /** subscription-api did not answer: cities it listed within {@code poller.fallback-max-age}. */
    @Transactional(readOnly = true)
    public List<String> recentlyActive() {
        Instant since = clock.instant().minus(properties.fallbackMaxAge());
        return repository.findByLastSeenActiveAtAfterOrderByCityKey(since).stream()
                .map(TrackedCity::getCityKey)
                .toList();
    }
}
