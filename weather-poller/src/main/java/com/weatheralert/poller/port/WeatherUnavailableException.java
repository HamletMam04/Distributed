package com.weatheralert.poller.port;

/**
 * No weather for a place right now: retries exhausted, circuit breaker open, or an unusable answer.
 * PollingService catches it PER CITY, so one failing city does not stop the others.
 */
public class WeatherUnavailableException extends RuntimeException {

    public WeatherUnavailableException(String message) {
        super(message);
    }

    public WeatherUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
