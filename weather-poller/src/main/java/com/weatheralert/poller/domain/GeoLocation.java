package com.weatheralert.poller.domain;

/**
 * Where a city is, in OUR terms (not Open-Meteo's JSON).
 *
 * @param resolvedName display name from geocoding, e.g. "Berlin"
 * @param countryCode  ISO code, e.g. "DE" (may be null for some places)
 */
public record GeoLocation(String resolvedName, String countryCode, double latitude, double longitude) {
}
