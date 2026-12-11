package com.weatheralert.poller.adapter.openmeteo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Mirror of the part of Open-Meteo's forecast JSON that we use. Example:
 * <pre>
 * {"latitude":52.52,"longitude":13.42, ...,
 *  "current":{"time":"2026-07-14T13:00","interval":900,"temperature_2m":32.4,
 *             "relative_humidity_2m":41,"precipitation":0.0,"wind_speed_10m":12.1}}
 * </pre>
 * Field names are THEIRS (snake_case, "_2m" = measured 2 m above ground), mapped with {@code @JsonProperty}.
 * All other fields of the response are ignored. Values are boxed ({@code Double}) so that a missing
 * value arrives as {@code null} and can be detected, instead of silently becoming 0.0.
 *
 * <p>Package-private: nothing outside the adapter package may depend on Open-Meteo's format.
 */
record OpenMeteoForecastResponse(Double latitude, Double longitude, Current current) {

    record Current(
            /* "2026-07-14T13:00": local time of the requested timezone (we request UTC), no zone suffix */
            String time,
            @JsonProperty("temperature_2m") Double temperature,
            @JsonProperty("relative_humidity_2m") Double relativeHumidity,
            @JsonProperty("precipitation") Double precipitation,
            @JsonProperty("wind_speed_10m") Double windSpeed) {
    }
}
