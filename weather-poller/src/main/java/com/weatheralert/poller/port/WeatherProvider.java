package com.weatheralert.poller.port;

import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.domain.WeatherSnapshot;

/**
 * PORT (ports and adapters): what PollingService needs, "current weather at a place", without any detail
 * of who provides it. Implemented by OpenMeteoWeatherAdapter (the real call) and by
 * ResilientWeatherProvider (the same call wrapped in retry + circuit breaker).
 */
public interface WeatherProvider {

    /** @throws WeatherUnavailableException if no weather could be obtained */
    WeatherSnapshot currentWeather(GeoLocation location);
}
