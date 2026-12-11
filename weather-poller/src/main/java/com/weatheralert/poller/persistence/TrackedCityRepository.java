package com.weatheralert.poller.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

/** REPOSITORY pattern. Primary key = city key. */
public interface TrackedCityRepository extends JpaRepository<TrackedCity, String> {

    /** Fallback list: cities subscription-api listed after {@code since}. */
    List<TrackedCity> findByLastSeenActiveAtAfterOrderByCityKey(Instant since);
}
