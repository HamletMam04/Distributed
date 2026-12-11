package com.weatheralert.poller.adapter.openmeteo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Mirror of Open-Meteo's geocoding JSON. Example:
 * <pre>
 * {"results":[{"id":2950159,"name":"Berlin","latitude":52.52437,"longitude":13.41053,
 *              "country_code":"DE","country":"Germany", ...}], "generationtime_ms":0.9}
 * </pre>
 * For an unknown name, {@code results} is MISSING (not an empty list), so it arrives as {@code null}.
 */
record OpenMeteoGeocodingResponse(List<Result> results) {

    record Result(String name, Double latitude, Double longitude,
                  @JsonProperty("country_code") String countryCode) {
    }
}
