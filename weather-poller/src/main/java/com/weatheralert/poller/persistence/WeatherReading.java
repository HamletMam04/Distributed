package com.weatheralert.poller.persistence;

import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One stored reading. Its {@code id} is also the {@code messageId} of the published message, so a reading
 * in the database and the message about it can always be matched (the evaluator builds alert ids from it).
 *
 * <p>Stores the place as well (name and coordinates at polling time), so the row is a complete record of
 * what was published and needs no join to answer {@code GET /api/readings/latest}.
 */
@Entity
@Table(name = "weather_reading")
public class WeatherReading {

    @Id
    private UUID id;

    @Column(name = "city_key", nullable = false)
    private String cityKey;

    @Column(name = "resolved_name")
    private String resolvedName;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    @Column(name = "temperature_c", nullable = false)
    private double temperatureC;

    @Column(name = "wind_speed_kmh", nullable = false)
    private double windSpeedKmh;

    @Column(name = "precipitation_mm", nullable = false)
    private double precipitationMm;

    @Column(name = "humidity_pct", nullable = false)
    private double humidityPct;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(name = "polled_at", nullable = false)
    private Instant polledAt;

    protected WeatherReading() {
    }

    public WeatherReading(UUID id, String cityKey, GeoLocation location, WeatherSnapshot snapshot, Instant polledAt) {
        this.id = id;
        this.cityKey = cityKey;
        this.resolvedName = location.resolvedName();
        this.latitude = location.latitude();
        this.longitude = location.longitude();
        this.temperatureC = snapshot.temperatureC();
        this.windSpeedKmh = snapshot.windSpeedKmh();
        this.precipitationMm = snapshot.precipitationMm();
        this.humidityPct = snapshot.humidityPct();
        this.observedAt = snapshot.observedAt();
        this.polledAt = polledAt;
    }

    /** The wire contract (common). Used for publishing AND as the response of GET /api/readings/latest. */
    public WeatherReadingMessage toMessage() {
        return new WeatherReadingMessage(id, cityKey, resolvedName, latitude, longitude,
                temperatureC, windSpeedKmh, precipitationMm, humidityPct, observedAt, polledAt);
    }

    public UUID getId() {
        return id;
    }

    public String getCityKey() {
        return cityKey;
    }

    public Instant getPolledAt() {
        return polledAt;
    }
}
