package com.weatheralert.poller.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** REPOSITORY pattern. {@code findFirst...OrderBy...Desc} = "the newest one" (SQL: ORDER BY ... DESC LIMIT 1). */
public interface WeatherReadingRepository extends JpaRepository<WeatherReading, UUID> {

    Optional<WeatherReading> findFirstByCityKeyOrderByPolledAtDesc(String cityKey);
}
