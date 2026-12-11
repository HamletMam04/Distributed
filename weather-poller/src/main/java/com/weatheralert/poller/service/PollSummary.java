package com.weatheralert.poller.service;

/**
 * Outcome of one poll cycle, for the log line and for tests.
 *
 * @param cities  how many city keys the cycle started with
 * @param polled  readings stored and published
 * @param skipped cities without coordinates (geocoding found no such place)
 * @param failed  cities that failed this cycle (Open-Meteo down, broker down, ...): tried again next cycle
 */
public record PollSummary(int cities, int polled, int skipped, int failed) {
}
