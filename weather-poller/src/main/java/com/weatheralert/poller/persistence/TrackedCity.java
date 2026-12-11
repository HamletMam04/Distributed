package com.weatheralert.poller.persistence;

import com.weatheralert.poller.domain.GeoLocation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Optional;

/**
 * A city the poller knows about. Two jobs (architecture.md §4.2):
 * <ol>
 *   <li><b>Geocoding cache</b> (NFR-09): coordinates are looked up once and kept here.</li>
 *   <li><b>Fallback city list</b> (FR-08): {@code lastSeenActiveAt} records when subscription-api last
 *       listed this city. If subscription-api is down, recently seen cities are polled anyway.</li>
 * </ol>
 * It is NOT a copy of the rules: it knows nothing about thresholds, users or channels.
 *
 * <p>Three geocoding states: not yet tried (no coordinates, not failed), geocoded (coordinates), and
 * failed (Open-Meteo knows no such place, e.g. a typo "Berln"). A failed city is not looked up again
 * on every cycle.
 */
@Entity
@Table(name = "tracked_city")
public class TrackedCity {

    @Id
    @Column(name = "city_key")
    private String cityKey;

    @Column(name = "resolved_name")
    private String resolvedName;

    @Column(name = "country_code")
    private String countryCode;

    /** Boxed: null until geocoded. A primitive double would be 0.0, which is a real place (in the Atlantic). */
    private Double latitude;

    private Double longitude;

    @Column(name = "geocoding_failed", nullable = false)
    private boolean geocodingFailed;

    @Column(name = "last_seen_active_at", nullable = false)
    private Instant lastSeenActiveAt;

    protected TrackedCity() {
    }

    public TrackedCity(String cityKey, Instant seenActiveAt) {
        this.cityKey = cityKey;
        this.lastSeenActiveAt = seenActiveAt;
    }

    /** subscription-api listed this city again. */
    public void seenActive(Instant now) {
        this.lastSeenActiveAt = now;
    }

    public void geocoded(GeoLocation location) {
        this.resolvedName = location.resolvedName();
        this.countryCode = location.countryCode();
        this.latitude = location.latitude();
        this.longitude = location.longitude();
        this.geocodingFailed = false;
    }

    public void markGeocodingFailed() {
        this.geocodingFailed = true;
    }

    public boolean isGeocoded() {
        return latitude != null && longitude != null;
    }

    /** The cached location, if geocoded. */
    public Optional<GeoLocation> location() {
        return isGeocoded()
                ? Optional.of(new GeoLocation(resolvedName, countryCode, latitude, longitude))
                : Optional.empty();
    }

    public String getCityKey() {
        return cityKey;
    }

    public String getResolvedName() {
        return resolvedName;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public Double getLatitude() {
        return latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public boolean isGeocodingFailed() {
        return geocodingFailed;
    }

    public Instant getLastSeenActiveAt() {
        return lastSeenActiveAt;
    }
}
