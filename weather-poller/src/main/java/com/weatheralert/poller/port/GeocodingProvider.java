package com.weatheralert.poller.port;

import com.weatheralert.poller.domain.GeoLocation;

import java.util.Optional;

/** PORT: city name → coordinates. */
public interface GeocodingProvider {

    /**
     * @return the best match, or empty if the provider knows no such place.
     *         Throws (any RuntimeException) if the provider could not be ASKED, e.g. network error:
     *         "unknown city" and "could not ask" must stay distinguishable.
     */
    Optional<GeoLocation> locate(String cityName);
}
