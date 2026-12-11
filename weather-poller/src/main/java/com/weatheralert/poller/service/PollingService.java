package com.weatheralert.poller.service;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;
import com.weatheralert.poller.messaging.ReadingPublisher;
import com.weatheralert.poller.persistence.TrackedCity;
import com.weatheralert.poller.persistence.TrackedCityRepository;
import com.weatheralert.poller.persistence.WeatherReading;
import com.weatheralert.poller.persistence.WeatherReadingRepository;
import com.weatheralert.poller.port.ActiveCitySource;
import com.weatheralert.poller.port.GeocodingProvider;
import com.weatheralert.poller.port.WeatherProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One poll cycle (UC-05). Depends only on PORTS (ActiveCitySource, GeocodingProvider, WeatherProvider):
 * it does not know that the cities come from subscription-api over HTTP, or the weather from Open-Meteo,
 * or that retries happen. That is why it can be unit-tested with three tiny fakes.
 *
 * <p><b>Failure isolation per city:</b> each city runs in its own try/catch. Open-Meteo failing for one
 * city, or the broker refusing one message, does not stop the others (UC-05 3.2a).
 *
 * <p><b>Deliberately NOT {@code @Transactional}.</b> A transaction around the cycle would hold a database
 * connection during slow HTTP calls (up to 5 s each, plus retries). Each repository call commits on its
 * own instead.
 *
 * <p><b>Save, then publish.</b> If publishing fails, the reading is stored but not sent, and the city counts
 * as failed. Acceptable here: readings are periodic, the next cycle brings a fresh one 10 minutes later.
 * (Compare alert-evaluator, where a lost alert is not acceptable and the publisher waits for a confirm.)
 */
@Service
public class PollingService {

    private static final Logger log = LoggerFactory.getLogger(PollingService.class);

    private final ActiveCitySource citySource;
    private final GeocodingProvider geocoding;
    private final WeatherProvider weather;            // the @Primary bean: ResilientWeatherProvider
    private final TrackedCityRepository cities;
    private final WeatherReadingRepository readings;
    private final ReadingPublisher publisher;
    private final Clock clock;

    public PollingService(ActiveCitySource citySource, GeocodingProvider geocoding, WeatherProvider weather,
                          TrackedCityRepository cities, WeatherReadingRepository readings,
                          ReadingPublisher publisher, Clock clock) {
        this.citySource = citySource;
        this.geocoding = geocoding;
        this.weather = weather;
        this.cities = cities;
        this.readings = readings;
        this.publisher = publisher;
        this.clock = clock;
    }

    public PollSummary pollAll() {
        List<String> keys = citySource.activeCityKeys();
        int polled = 0;
        int skipped = 0;
        int failed = 0;
        for (String key : keys) {
            try {
                if (pollCity(key)) {
                    polled++;
                } else {
                    skipped++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("Polling '{}' failed this cycle: {}", key, e.getMessage());
            }
        }
        return new PollSummary(keys.size(), polled, skipped, failed);
    }

    /** @return true if a reading was stored and published, false if the city has no known location */
    private boolean pollCity(String cityKey) {
        Optional<GeoLocation> location = resolveLocation(cityKey);
        if (location.isEmpty()) {
            return false;
        }
        WeatherSnapshot snapshot = weather.currentWeather(location.get());
        // The id is created HERE and becomes both the primary key and the messageId of the published message.
        WeatherReading reading = new WeatherReading(UUID.randomUUID(), cityKey, location.get(), snapshot, clock.instant());
        readings.save(reading);
        publisher.publish(reading.toMessage());
        return true;
    }

    /**
     * Coordinates from the cache, or from geocoding ONCE (NFR-09).
     * If geocoding throws (network), nothing is stored, so the next cycle tries again.
     * If it answers "no such place", that is stored, so we do not ask again every 10 minutes.
     */
    private Optional<GeoLocation> resolveLocation(String cityKey) {
        // Normally present: SubscriptionApiClient has just recorded it. orElseGet covers any other ActiveCitySource.
        TrackedCity city = cities.findById(cityKey).orElseGet(() -> new TrackedCity(cityKey, clock.instant()));
        if (city.isGeocoded()) {
            return city.location();
        }
        if (city.isGeocodingFailed()) {
            log.debug("Skipping '{}': geocoding found no such place earlier", cityKey);
            return Optional.empty();
        }
        Optional<GeoLocation> found = geocoding.locate(cityKey);
        if (found.isPresent()) {
            city.geocoded(found.get());
            log.info("Geocoded '{}' → {} ({}) {}, {}", cityKey, found.get().resolvedName(),
                    found.get().countryCode(), found.get().latitude(), found.get().longitude());
        } else {
            city.markGeocodingFailed();
            log.warn("Geocoding found no place named '{}'. The city is skipped from now on.", cityKey);
        }
        cities.save(city);   // not in a transaction here, so changes must be saved explicitly
        return found;
    }
}
